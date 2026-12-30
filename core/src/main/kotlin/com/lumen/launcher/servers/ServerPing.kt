package com.lumen.launcher.servers

import com.lumen.launcher.util.UrlSafety
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Hashtable
import javax.naming.directory.Attribute
import javax.naming.directory.Attributes
import javax.naming.directory.DirContext
import javax.naming.directory.InitialDirContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** Status returned by a Minecraft Server List Ping (SLP). */
@Serializable
data class ServerStatus(
    val versionName: String?,
    val protocol: Int?,
    val playersOnline: Int,
    val playersMax: Int,
    val samplePlayers: List<String>,
    val motd: String,
    /** The MOTD with its `§` codes intact, for a client that wants to draw them as styles. */
    val motdRaw: String = motd,
    /** Validated `data:image/png;base64,...` favicon string, or `null` if absent/invalid. */
    val favicon: String?,
    val latencyMs: Long,
)

/** Parsed `_minecraft._tcp` record; the port is what the TCP socket connects to. */
internal data class SrvTarget(val host: String, val port: Int)

/** Injectable sockets and DNS so the framing and SSRF guards can be tested without a network. */
internal interface PingTransport {
    fun resolveSrv(host: String): SrvTarget?
    fun open(host: String, port: Int, timeoutMs: Int): Socket
}

/** DNS SRV lookup via `javax.naming`, with no new dependency and no global DNS state. */
internal object JndiSrvResolver {
    fun resolve(host: String): SrvTarget? = runCatching {
        val env = Hashtable<String, String>()
        // Explicit DNS factory + dns: URL is required on the desktop JVM; the default LDAP
        // context has no SRV attribute and `search()` is unsupported by the DNS provider.
        env[DirContext.INITIAL_CONTEXT_FACTORY] = "com.sun.jndi.dns.DnsContextFactory"
        env[DirContext.PROVIDER_URL] = "dns:"
        env["com.sun.jndi.dns.timeout.initial"] = "1500"
        env["com.sun.jndi.dns.timeout.retries"] = "1"
        val context = InitialDirContext(env)
        try {
            val attributes: Attributes = context.getAttributes("_minecraft._tcp.$host", arrayOf("SRV"))
            val attribute: Attribute = attributes.get("SRV") ?: return null
            val records = mutableListOf<Triple<Int, Int, SrvTarget>>()
            for (i in 0 until attribute.size()) {
                val parts = attribute.get(i).toString().split(" ").filter { it.isNotBlank() }
                if (parts.size < 4) continue
                val target = parts[3].removeSuffix(".")
                val port = parts[2].toIntOrNull() ?: continue
                val priority = parts[0].toIntOrNull() ?: continue
                // SRV order is (priority, weight, port, target). Deterministic sorting prevents
                // latency jitter when a server publishes multiple SRV targets.
                val weight = parts[1].toIntOrNull() ?: 0
                records += Triple(priority, weight, SrvTarget(target, port))
            }
            records.sortWith(
                compareBy<Triple<Int, Int, SrvTarget>> { it.first }
                    .thenByDescending { it.second }
                    .thenBy { it.third.port },
            )
            records.firstOrNull()?.third
        } finally {
            runCatching { context.close() }
        }
    }.getOrNull()
}

/**
 * Lightweight, hardened Minecraft Server List Ping (SLP) client over standard [java.net.Socket].
 *
 * Implements the full TCP SLP exchange (Handshake `0x00`, Status Request `0x00`, Status Response
 * `0x00`, Ping `0x01`, Pong `0x01`) with:
 * - optional `_minecraft._tcp.<host>` SRV lookup (falling back to the supplied port / 25565);
 * - strict connect/read timeouts (default 3.5 s, hard cap 10 s);
 * - strict 256 KiB response packet limit to prevent OOM on malicious servers;
 * - base64 PNG favicon signature, dimension, and byte-size validation;
 * - SSRF and host/port validation (rejects control characters, cloud metadata/link-local/multicast,
 *   and SRV redirection from public domains into private or loopback subnets).
 */
object ServerPing {

    /** Protocol 767 (1.21+); -1 causes some proxies to reply with legacy/garbled MOTD. */
    private const val HANDSHAKE_PROTOCOL = 767
    private const val STATUS_STATE = 1

    const val DEFAULT_PORT = 25565
    const val DEFAULT_TIMEOUT_MS = 3_500
    const val MIN_TIMEOUT_MS = 100
    const val MAX_TIMEOUT_MS = 10_000

    /** Hard ceiling on SLP response packets (256 KiB) to prevent OOM DoS from hostile servers. */
    const val MAX_PACKET_BYTES = 256 * 1024
    const val MAX_STRING_BYTES = 256 * 1024
    private const val MAX_PONG_PACKET_BYTES = 32
    private const val MAX_VARINT_BYTES = 5

    /** Hard limits for base64-encoded PNG server favicons (standard Minecraft icons are 64x64). */
    const val MAX_FAVICON_BASE64_CHARS = 96 * 1024
    const val MAX_FAVICON_BYTES = 64 * 1024
    const val MAX_FAVICON_DIMENSION = 256

    private const val PNG_DATA_URI_PREFIX = "data:image/png;base64,"
    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    )
    private val HOST_CHARS_REGEX = Regex("""^[a-zA-Z0-9._:-]+$""")
    private val IPV4_LITERAL_REGEX = Regex("""^\d{1,3}(?:\.\d{1,3}){3}$""")

    internal val transport: PingTransport = object : PingTransport {
        override fun resolveSrv(host: String) = JndiSrvResolver.resolve(host)
        override fun open(host: String, port: Int, timeoutMs: Int): Socket = Socket().apply {
            connect(InetSocketAddress(host, port), timeoutMs)
            soTimeout = timeoutMs
            tcpNoDelay = true
        }
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    /** Suspending SLP ping executed on [Dispatchers.IO]. */
    suspend fun ping(
        host: String,
        port: Int = DEFAULT_PORT,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
    ): ServerStatus = withContext(Dispatchers.IO) {
        pingBlocking(host, port, timeoutMs)
    }

    /**
     * Blocking SLP ping for callers already on an I/O thread.
     *
     * Validates host/port against control characters and SSRF traps, resolves `_minecraft._tcp`
     * SRV records for public hostnames (with private-IP SRV redirect protection), and enforces
     * strict timeouts and a 256 KiB response ceiling.
     */
    fun pingBlocking(
        host: String,
        port: Int = DEFAULT_PORT,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
    ): ServerStatus = pingBlocking(host, port, timeoutMs, transport)

    /**
     * Validate a target hostname/IP and port for an SLP TCP connection.
     *
     * Allows public domains/IPs as well as explicitly entered local addresses (`localhost`,
     * `127.x`, `10.x`, `172.16-31.x`, `192.168.x`) while strictly blocking control characters,
     * URL schemes/paths, unspecified (`0.0.0.0`), cloud metadata/link-local (`169.254.x.x`,
     * `fe80::`), multicast, and out-of-range ports.
     */
    fun validateTarget(rawHost: String, port: Int): Pair<String, Int> {
        if (port !in 1..65535) {
            throw IOException("Invalid server port: $port")
        }
        val trimmed = rawHost.trim()
        if (trimmed.isEmpty() || trimmed.length > 253) {
            throw IOException("Invalid server host length")
        }
        if (trimmed.any { it.isWhitespace() || it.code < 0x20 || it == '\u007F' }) {
            throw IOException("Control characters or whitespace are not allowed in server host")
        }
        if (trimmed.startsWith("-") || "://" in trimmed || '/' in trimmed || '\\' in trimmed ||
            '@' in trimmed || '?' in trimmed || '#' in trimmed
        ) {
            throw IOException("Invalid characters in server host")
        }
        val unbracketed = if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
            trimmed.substring(1, trimmed.length - 1)
        } else {
            trimmed
        }
        if (unbracketed.isEmpty() || !HOST_CHARS_REGEX.matches(unbracketed)) {
            throw IOException("Malformed server host")
        }
        if (isAlwaysForbiddenSlpHost(unbracketed)) {
            throw IOException("Blocked non-routable or metadata server host: $unbracketed")
        }
        return unbracketed to port
    }

    /** Testable core: [transport] can be replaced with a scripted socket pair. */
    internal fun pingBlocking(
        host: String,
        port: Int,
        timeoutMs: Int,
        transport: PingTransport,
    ): ServerStatus {
        val (cleanHost, cleanPort) = validateTarget(host, port)
        val safeTimeout = timeoutMs.coerceIn(MIN_TIMEOUT_MS, MAX_TIMEOUT_MS)

        // Only query DNS SRV for public domain names (RFC 2782 excludes IP literals & localhost).
        val shouldLookupSrv = !isIpLiteralOrLocal(cleanHost)
        val srv = if (shouldLookupSrv) transport.resolveSrv(cleanHost) else null
        val (targetHost, targetPort) = if (srv != null) {
            val (srvHost, srvPort) = validateTarget(srv.host, srv.port)
            // SSRF guard: a public domain's SRV record must never redirect into loopback/private space.
            if (!UrlSafety.isBlockedHost(cleanHost) && UrlSafety.isBlockedHost(srvHost)) {
                throw IOException("SRV record redirected public host '$cleanHost' to blocked private target '$srvHost'")
            }
            srvHost to srvPort
        } else {
            cleanHost to cleanPort
        }

        transport.open(targetHost, targetPort, safeTimeout).use { socket ->
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            val statusSentAt = System.nanoTime()

            // 1. Handshake (0x00) + Status Request (0x00)
            writePacket(output) { packet ->
                writeVarInt(packet, 0x00)
                writeVarInt(packet, HANDSHAKE_PROTOCOL)
                // Handshake carries the hostname the user entered, never "host:port".
                writeString(packet, cleanHost)
                // Port is an unsigned big-endian 16-bit integer.
                writeShort(packet, cleanPort and 0xFFFF)
                writeVarInt(packet, STATUS_STATE)
            }
            writePacket(output) { packet -> writeVarInt(packet, 0x00) }

            // 2. Status Response (0x00) with hard 256 KiB ceiling
            val responseLength = readVarInt(input)
            if (responseLength <= 0 || responseLength > MAX_PACKET_BYTES) {
                throw IOException("Invalid response length: $responseLength (limit $MAX_PACKET_BYTES)")
            }
            val packet = ByteArray(responseLength)
            readFully(input, packet)

            val body = ByteArrayInputStream(packet)
            val packetId = readVarInt(body)
            if (packetId != 0x00) throw IOException("Unexpected packet id: $packetId")
            val payload = readString(body)
            val root = parseStatus(payload)
            val statusLatencyMs = ((System.nanoTime() - statusSentAt) / 1_000_000L).coerceAtLeast(0L)

            // 3. Ping (0x01) / Pong (0x01) for accurate RTT; fall back to status elapsed time if
            // the proxy closes the socket right after sending the JSON status payload.
            val pingLatencyMs = tryMeasurePingPong(input, output) ?: statusLatencyMs
            return toStatus(root, pingLatencyMs)
        }
    }

    private fun tryMeasurePingPong(input: InputStream, output: OutputStream): Long? = runCatching {
        val token = System.nanoTime()
        val pingSentAt = System.nanoTime()
        writePacket(output) { packet ->
            writeVarInt(packet, 0x01)
            writeLongBigEndian(packet, token)
        }
        val pongLength = readVarInt(input)
        if (pongLength <= 0 || pongLength > MAX_PONG_PACKET_BYTES) {
            return@runCatching null
        }
        val pongPacket = ByteArray(pongLength)
        readFully(input, pongPacket)
        val pongBody = ByteArrayInputStream(pongPacket)
        val pongId = readVarInt(pongBody)
        if (pongId != 0x01) return@runCatching null
        val echoed = readLongBigEndian(pongBody)
        if (echoed != token) return@runCatching null
        ((System.nanoTime() - pingSentAt) / 1_000_000L).coerceAtLeast(1L)
    }.getOrNull()

    /** Flatten a MOTD that is either a bare string or a chat-component tree, stripping `§` codes. */
    fun motdToPlain(element: JsonElement): String = stripFormatting(plainText(element)).trim()

    /**
     * Flatten the MOTD while preserving its `§` section codes so the UI can style legacy colours.
     */
    fun motdToPlainKeepCodes(element: JsonElement): String = plainText(element).trim()

    /** Component tree flattened without trimming, so a space in one component survives joining. */
    private fun plainText(element: JsonElement): String = when (element) {
        is JsonPrimitive -> if (element.isString) element.content else ""
        is JsonArray -> element.joinToString("") { child -> plainText(child) }
        is JsonObject -> buildString {
            element["text"]?.let { append(plainText(it)) }
            element["extra"]?.let { extra ->
                if (extra is JsonArray) extra.forEach { append(plainText(it)) }
                else append(plainText(extra))
            }
            if (isEmpty()) {
                // Best effort for untranslated components: the key plus its arguments.
                element["translate"]?.asStringOrNull()?.let { append(it) }
                (element["with"] as? JsonArray)?.forEach { append(plainText(it)) }
            }
        }
        else -> ""
    }

    /**
     * Remove Minecraft `§` colour, hex (`§#RRGGBB` / `§x§R§R§G§G§B§B`), and style codes while
     * keeping the visible text intact.
     */
    fun stripFormatting(value: String): String = buildString(value.length) {
        var index = 0
        while (index < value.length) {
            if (value[index] == '§') {
                if (index + 1 >= value.length) {
                    index++
                } else if (value[index + 1] == '#' && index + 7 < value.length &&
                    value.substring(index + 2, index + 8).all { it.isHexDigit() }
                ) {
                    index += 8
                } else {
                    index += 2
                }
            } else {
                append(value[index])
                index++
            }
        }
    }

    /**
     * Validate a server's `data:image/png;base64,...` favicon string and return the decoded PNG
     * bytes, or `null` if missing, malformed, oversized, or not a genuine bounded PNG image.
     */
    fun decodeFaviconPng(rawFavicon: String?): ByteArray? {
        val cleanBase64 = extractValidFaviconBase64(rawFavicon) ?: return null
        val bytes = runCatching { Base64.getDecoder().decode(cleanBase64) }.getOrNull() ?: return null
        if (!isValidBoundedPng(bytes)) return null
        return bytes
    }

    /**
     * Validate and normalize a server favicon to a clean `data:image/png;base64,...` string,
     * returning `null` if the payload is not a valid PNG within [MAX_FAVICON_BYTES].
     */
    fun sanitizeFavicon(rawFavicon: String?): String? {
        val cleanBase64 = extractValidFaviconBase64(rawFavicon) ?: return null
        val bytes = runCatching { Base64.getDecoder().decode(cleanBase64) }.getOrNull() ?: return null
        if (!isValidBoundedPng(bytes)) return null
        return "$PNG_DATA_URI_PREFIX$cleanBase64"
    }

    private fun extractValidFaviconBase64(rawFavicon: String?): String? {
        val trimmed = rawFavicon?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (!trimmed.startsWith(PNG_DATA_URI_PREFIX, ignoreCase = true)) return null
        val rawBody = trimmed.substring(PNG_DATA_URI_PREFIX.length)
        if (rawBody.length > MAX_FAVICON_BASE64_CHARS + 2048) return null
        // Some Minecraft servers insert line breaks inside base64 strings; strip CR/LF/spaces only.
        val cleaned = buildString(rawBody.length) {
            for (ch in rawBody) {
                when (ch) {
                    '\r', '\n', ' ', '\t' -> Unit
                    else -> append(ch)
                }
            }
        }
        if (cleaned.isEmpty() || cleaned.length > MAX_FAVICON_BASE64_CHARS) return null
        return cleaned
    }

    private fun isValidBoundedPng(bytes: ByteArray): Boolean {
        if (bytes.size < 24 || bytes.size > MAX_FAVICON_BYTES) return false
        for (i in PNG_SIGNATURE.indices) {
            if (bytes[i] != PNG_SIGNATURE[i]) return false
        }
        // Validate IHDR chunk header at offset 12..15 and image dimensions at 16..23.
        val isIhdr = bytes[12] == 'I'.code.toByte() &&
            bytes[13] == 'H'.code.toByte() &&
            bytes[14] == 'D'.code.toByte() &&
            bytes[15] == 'R'.code.toByte()
        if (!isIhdr) return false
        val width = readIntBigEndian(bytes, 16)
        val height = readIntBigEndian(bytes, 20)
        return width in 1..MAX_FAVICON_DIMENSION && height in 1..MAX_FAVICON_DIMENSION
    }

    private fun readIntBigEndian(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)

    private fun isIpLiteralOrLocal(host: String): Boolean {
        val lower = host.lowercase().trimEnd('.')
        if (lower == "localhost" || lower.endsWith(".localhost") || lower.endsWith(".local")) return true
        if (IPV4_LITERAL_REGEX.matches(lower) || ':' in lower) return true
        return false
    }

    private fun isAlwaysForbiddenSlpHost(host: String): Boolean {
        val lower = host.lowercase().trimEnd('.')
        if (IPV4_LITERAL_REGEX.matches(lower)) {
            val parts = lower.split('.').map { it.toIntOrNull() ?: return true }
            if (parts.any { it !in 0..255 }) return true
            val a = parts[0]
            val b = parts[1]
            // Block 0.0.0.0/8, cloud metadata/link-local 169.254.0.0/16, and multicast/reserved >= 224.
            if (a == 0) return true
            if (a == 169 && b == 254) return true
            if (a >= 224) return true
            return false
        }
        if (':' in lower) {
            val addr = runCatching { InetAddress.getByName(lower) }.getOrNull() ?: return true
            if (addr.isAnyLocalAddress || addr.isLinkLocalAddress || addr.isMulticastAddress) return true
            if (addr is Inet6Address) {
                val b = addr.address
                val isMapped = (0 until 10).all { b[it].toInt() == 0 } &&
                    (b[10].toInt() and 0xFF) == 0xFF &&
                    (b[11].toInt() and 0xFF) == 0xFF
                if (isMapped) {
                    val v4a = b[12].toInt() and 0xFF
                    val v4b = b[13].toInt() and 0xFF
                    if (v4a == 0 || (v4a == 169 && v4b == 254) || v4a >= 224) return true
                }
            }
            if (addr is Inet4Address) {
                val b = addr.address
                val a = b[0].toInt() and 0xFF
                val second = b[1].toInt() and 0xFF
                if (a == 0 || (a == 169 && second == 254) || a >= 224) return true
            }
        }
        return false
    }

    private fun Char.isHexDigit(): Boolean =
        this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

    // -- wire helpers --------------------------------------------------------

    private fun parseStatus(payload: String): JsonObject = try {
        json.parseToJsonElement(payload) as? JsonObject
            ?: throw IOException("Server response is not a JSON object")
    } catch (e: SerializationException) {
        throw IOException("Server returned malformed JSON", e)
    } catch (e: IllegalArgumentException) {
        throw IOException("Server returned malformed JSON", e)
    }

    private fun toStatus(root: JsonObject, latency: Long): ServerStatus {
        val players = root["players"] as? JsonObject
        val version = root["version"] as? JsonObject
        val sample = (players?.get("sample") as? JsonArray)
            ?.mapNotNull { entry -> (entry as? JsonObject)?.get("name")?.asStringOrNull() }
            .orEmpty()
        return ServerStatus(
            versionName = version?.get("name")?.asStringOrNull()?.let(::stripFormatting),
            protocol = (version?.get("protocol") as? JsonPrimitive)?.intOrNull,
            playersOnline = ((players?.get("online") as? JsonPrimitive)?.intOrNull ?: 0).coerceAtLeast(0),
            playersMax = ((players?.get("max") as? JsonPrimitive)?.intOrNull ?: 0).coerceAtLeast(0),
            samplePlayers = sample,
            motd = root["description"]?.let(::motdToPlain).orEmpty(),
            motdRaw = root["description"]?.let(::motdToPlainKeepCodes).orEmpty(),
            favicon = sanitizeFavicon(root["favicon"]?.asStringOrNull()),
            latencyMs = latency.coerceAtLeast(0L),
        )
    }

    internal inline fun writePacket(output: OutputStream, body: (OutputStream) -> Unit) {
        val buffer = ByteArrayOutputStream(128)
        body(buffer)
        val bytes = buffer.toByteArray()
        writeVarInt(output, bytes.size)
        output.write(bytes)
        output.flush()
    }

    /** The handshake port is a big-endian unsigned 16-bit field, unlike the surrounding VarInts. */
    internal fun writeShort(out: OutputStream, value: Int) {
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    /** Encode a signed 32-bit value as a Minecraft VarInt. */
    internal fun writeVarInt(out: OutputStream, value: Int) {
        var remaining = value
        var index = 0
        while (true) {
            val chunk = remaining and 0x7F
            remaining = remaining ushr 7
            if (remaining == 0) {
                out.write(chunk)
                return
            }
            out.write(chunk or 0x80)
            index++
            if (index >= MAX_VARINT_BYTES) throw IOException("Value does not fit into a VarInt: $value")
        }
    }

    /** Decode a Minecraft VarInt; a truncated or overlong encoding throws [IOException]. */
    internal fun readVarInt(input: InputStream): Int {
        var value = 0
        var index = 0
        while (index < MAX_VARINT_BYTES) {
            val byte = input.read()
            if (byte < 0) throw IOException("Truncated VarInt in stream")
            value = value or ((byte and 0x7F) shl (7 * index))
            if (byte and 0x80 == 0) return value
            index++
        }
        throw IOException("VarInt is too long")
    }

    /** Fill [buffer] completely or throw when the stream ends early. */
    internal fun readFully(input: InputStream, buffer: ByteArray) {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read < 0) throw IOException("Truncated packet in stream")
            offset += read
        }
    }

    private fun writeString(out: OutputStream, value: String) {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        if (bytes.size > MAX_STRING_BYTES) throw IOException("String too long for packet")
        writeVarInt(out, bytes.size)
        out.write(bytes)
    }

    private fun readString(input: InputStream): String {
        val length = readVarInt(input)
        if (length < 0 || length > MAX_STRING_BYTES) throw IOException("Invalid string length: $length")
        val bytes = ByteArray(length)
        readFully(input, bytes)
        return String(bytes, StandardCharsets.UTF_8)
    }

    internal fun writeLongBigEndian(out: OutputStream, value: Long) {
        for (shift in 56 downTo 0 step 8) {
            out.write(((value ushr shift) and 0xFFL).toInt())
        }
    }

    internal fun readLongBigEndian(input: InputStream): Long {
        val bytes = ByteArray(8)
        readFully(input, bytes)
        var value = 0L
        for (b in bytes) {
            value = (value shl 8) or (b.toLong() and 0xFFL)
        }
        return value
    }

    private fun JsonElement.asStringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull
}
