package com.lumen.launcher.servers

import com.lumen.launcher.db.Database
import com.lumen.launcher.instances.InstanceDraft
import com.lumen.launcher.instances.InstanceService
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class ServerPingTest {

    private fun roundTrip(value: Int): Int {
        val buffer = ByteArrayOutputStream()
        ServerPing.writeVarInt(buffer, value)
        val bytes = buffer.toByteArray()
        return ServerPing.readVarInt(ByteArrayInputStream(bytes))
    }

    @ParameterizedTest(name = "VarInt round-trip {0}")
    @ValueSource(ints = [0, 1, 127, 128, 255, 2097151, 2147483647, -1])
    fun `varint round trip for boundary values`(value: Int) {
        assertEquals(value, roundTrip(value))
    }

    @Test
    fun `varint uses the documented byte widths`() {
        fun encoded(value: Int): ByteArray = ByteArrayOutputStream().also { ServerPing.writeVarInt(it, value) }.toByteArray()

        assertContentEquals(byteArrayOf(0x00), encoded(0))
        assertContentEquals(byteArrayOf(0x01), encoded(1))
        assertContentEquals(byteArrayOf(0x7F), encoded(127))
        assertContentEquals(byteArrayOf(0x80.toByte(), 0x01), encoded(128))
        assertContentEquals(byteArrayOf(0xFF.toByte(), 0x01), encoded(255))
        assertContentEquals(byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0x7F), encoded(2097151))
        assertContentEquals(
            byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x07),
            encoded(Int.MAX_VALUE),
        )
    }

    @Test
    fun `varint encoding of a five byte sequence is the longest allowed`() {
        val bytes = ByteArrayOutputStream().also { ServerPing.writeVarInt(it, Int.MAX_VALUE) }.toByteArray()
        assertEquals(5, bytes.size)
        assertEquals(Int.MAX_VALUE, ServerPing.readVarInt(ByteArrayInputStream(bytes)))
    }

    @ParameterizedTest(name = "truncated VarInt throws ({0})")
    @ValueSource(strings = ["", "0x80"])
    fun `reading a varint from a truncated stream throws`(hex: String) {
        val bytes = if (hex.isEmpty()) ByteArray(0) else byteArrayOf(0x80.toByte())
        val input = ByteArrayInputStream(bytes)
        val failure = assertFailsWith<IOException> { ServerPing.readVarInt(input) }
        assertTrue(failure.message.orEmpty().isNotEmpty())
    }

    @Test
    fun `overlong varint throws instead of returning a value`() {
        val bytes = byteArrayOf(0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x01)
        assertFailsWith<IOException> { ServerPing.readVarInt(ByteArrayInputStream(bytes)) }
    }

    @Test
    fun `readFully rejects a short packet`() {
        val input = ByteArrayInputStream(byteArrayOf(1, 2, 3))
        assertFailsWith<IOException> { ServerPing.readFully(input, ByteArray(8)) }
    }

    @Test
    fun `motd from a plain string`() {
        val element = Json.parseToJsonElement("\"Простой MOTD\"")
        assertEquals("Простой MOTD", ServerPing.motdToPlain(element))
    }

    @Test
    fun `motd from a text component`() {
        val element = Json.parseToJsonElement("""{"text":"A"}""")
        assertEquals("A", ServerPing.motdToPlain(element))
    }

    @Test
    fun `motd from a component with extra entries`() {
        val element = Json.parseToJsonElement("""{"text":"A","extra":[{"text":"B"},{"text":"C"}]}""")
        assertEquals("ABC", ServerPing.motdToPlain(element))
    }

    @Test
    fun `motd from nested extra entries keeps document order`() {
        val element = Json.parseToJsonElement(
            """{"text":"A","extra":[{"text":"B","extra":[{"text":"B2"}]},{"text":"C"}]}""",
        )
        assertEquals("ABB2C", ServerPing.motdToPlain(element))
    }

    @Test
    fun `motd falls back to the translate key when no text is present`() {
        val element = Json.parseToJsonElement("""{"translate":"multiplayer.status.full"}""")
        assertEquals("multiplayer.status.full", ServerPing.motdToPlain(element))
    }

    @Test
    fun `legacy formatting codes are stripped`() {
        assertEquals("Green text", ServerPing.motdToPlain(Json.parseToJsonElement("\"§aGreen §rtext\"")))
    }

    @Test
    fun `stripFormatting removes codes at the end of the string and hex sequences`() {
        assertEquals("Hello", ServerPing.stripFormatting("Hello§r"))
        assertEquals("", ServerPing.stripFormatting("§a§b"))
        assertEquals("Trailing", ServerPing.stripFormatting("Trailing§"))
        assertEquals("HexColor", ServerPing.stripFormatting("§#FFAA00Hex§x§1§2§3§4§5§6Color"))
    }

    @Test
    fun `motd from a json array of components`() {
        val element = Json.parseToJsonElement("""[{"text":"A "},{"text":"B"}]""")
        assertEquals("A B", ServerPing.motdToPlain(element))
    }

    @Test
    fun `motd from a non-string primitive is empty`() {
        assertEquals("", ServerPing.motdToPlain(Json.parseToJsonElement("42")))
        assertEquals("", ServerPing.motdToPlain(Json.parseToJsonElement("{}")))
    }

    // -- status decoding through a real socket-less path is covered above; the packet ------
    // framing helper is exercised indirectly by the VarInt tests. A wrong port must fail
    // fast rather than hang, which is asserted here with a loopback connect to a closed port.
    @Test
    fun `ping to a closed loopback port fails within the timeout`() {
        assertFailsWith<IOException> {
            ServerPing.pingBlocking("127.0.0.1", port = 1, timeoutMs = 500)
        }
    }

    private fun validPngBase64(width: Int = 64, height: Int = 64): String {
        val img = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until height) {
            for (x in 0 until width) {
                img.setRGB(x, y, (0xFF shl 24) or ((x * 3) shl 16) or ((y * 3) shl 8) or ((x + y) and 0xFF))
            }
        }
        val out = ByteArrayOutputStream()
        ImageIO.write(img, "png", out)
        return Base64.getEncoder().encodeToString(out.toByteArray())
    }

    @Test
    fun `a multi-packet response with a valid PNG favicon is decoded without a pong`() {
        val icon = validPngBase64(64, 64)
        val payload = """{"version":{"name":"1.21","protocol":767},"players":{"online":12,"max":20},""" +
            """"description":{"text":"Hello"},"favicon":"data:image/png;base64,$icon"}"""
        val response = ByteArrayOutputStream().also { out ->
            val body = ByteArrayOutputStream().also { body ->
                ServerPing.writeVarInt(body, 0x00)
                val jsonBytes = payload.toByteArray(StandardCharsets.UTF_8)
                ServerPing.writeVarInt(body, jsonBytes.size)
                body.write(jsonBytes)
            }.toByteArray()
            ServerPing.writeVarInt(out, body.size)
            out.write(body)
        }.toByteArray()

        var connectedHost = ""
        var connectedPort = 0
        val written = ByteArrayOutputStream()
        // Deliberately short reads: a multi-kilobyte JSON cannot arrive in a single TCP segment.
        class ChunkedInput(private val bytes: ByteArray) : InputStream() {
            private var offset = 0
            override fun read(): Int = if (offset >= bytes.size) -1 else bytes[offset++].toInt() and 0xFF
            override fun read(buffer: ByteArray, off: Int, len: Int): Int {
                if (offset >= bytes.size) return -1
                val count = minOf(len, 7, bytes.size - offset)
                System.arraycopy(bytes, offset, buffer, off, count)
                offset += count
                return count
            }
        }
        val transport = object : PingTransport {
            override fun resolveSrv(host: String) = SrvTarget("mc.hypixel.net", 25566)
            override fun open(host: String, port: Int, timeoutMs: Int): Socket {
                connectedHost = host
                connectedPort = port
                return object : Socket() {
                    override fun getInputStream() = ChunkedInput(response)
                    override fun getOutputStream(): OutputStream = written
                    override fun close() = Unit
                }
            }
        }

        val status = ServerPing.pingBlocking("mc.hypixel.net", 25565, 4_000, transport)
        assertEquals("1.21", status.versionName)
        assertEquals(767, status.protocol)
        assertEquals(12, status.playersOnline)
        assertEquals("Hello", status.motd)
        assertEquals(icon.length + "data:image/png;base64,".length, status.favicon?.length)
        assertNotNull(ServerPing.decodeFaviconPng(status.favicon))
        assertEquals("mc.hypixel.net", connectedHost)
        assertEquals(25566, connectedPort)

        // The handshake still carries the clean hostname and the original port, never "host:port".
        val handshake = written.toByteArray()
        val cursor = ByteArrayInputStream(handshake)
        val packetLength = ServerPing.readVarInt(cursor)
        assertTrue(packetLength in 1..handshake.size - 1)
        assertEquals(0, ServerPing.readVarInt(cursor)) // handshake id
        assertEquals(767, ServerPing.readVarInt(cursor)) // protocol
        val addressLength = ServerPing.readVarInt(cursor)
        val address = ByteArray(addressLength).also { ServerPing.readFully(cursor, it) }.toString(StandardCharsets.UTF_8)
        assertEquals("mc.hypixel.net", address)
        val portBytes = ByteArray(2).also { ServerPing.readFully(cursor, it) }
        assertEquals(25565, (portBytes[0].toInt() and 0xFF shl 8) or (portBytes[1].toInt() and 0xFF))
        assertEquals(1, ServerPing.readVarInt(cursor))
    }

    @Test
    fun `oversized packet exceeding 256 KiB limit is rejected before reading payload`() {
        val oversizedHeader = ByteArrayOutputStream().also { out ->
            ServerPing.writeVarInt(out, ServerPing.MAX_PACKET_BYTES + 1)
        }.toByteArray()

        val transport = object : PingTransport {
            override fun resolveSrv(host: String): SrvTarget? = null
            override fun open(host: String, port: Int, timeoutMs: Int): Socket = object : Socket() {
                override fun getInputStream(): InputStream = ByteArrayInputStream(oversizedHeader)
                override fun getOutputStream(): OutputStream = ByteArrayOutputStream()
                override fun close() = Unit
            }
        }

        val err = assertFailsWith<IOException> {
            ServerPing.pingBlocking("play.example.com", 25565, 3_500, transport)
        }
        assertTrue(err.message.orEmpty().contains("Invalid response length"))
    }

    @Test
    fun `favicon validation accepts valid PNG and rejects non-PNG, oversized, or huge-dimension payloads`() {
        val valid = "data:image/png;base64,${validPngBase64(32, 32)}"
        assertNotNull(ServerPing.sanitizeFavicon(valid))
        assertNotNull(ServerPing.decodeFaviconPng(valid))

        // Invalid magic header (plain text encoded as base64)
        val fakePng = "data:image/png;base64,${Base64.getEncoder().encodeToString("NOT_A_PNG_FILE_AT_ALL_1234567890".toByteArray())}"
        assertNull(ServerPing.sanitizeFavicon(fakePng))

        // Wrong MIME prefix
        assertNull(ServerPing.sanitizeFavicon("data:image/svg+xml;base64,PHN2Zz48L3N2Zz4="))

        // Oversized base64 string
        val huge = "data:image/png;base64," + "A".repeat(ServerPing.MAX_FAVICON_BASE64_CHARS + 5000)
        assertNull(ServerPing.sanitizeFavicon(huge))

        // PNG header with spoofed 4096x4096 dimensions in IHDR (decompression bomb guard)
        val spoofed = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D,
            'I'.code.toByte(), 'H'.code.toByte(), 'D'.code.toByte(), 'R'.code.toByte(),
            0x00, 0x00, 0x10, 0x00, // width = 4096
            0x00, 0x00, 0x10, 0x00, // height = 4096
            0x08, 0x06, 0x00, 0x00, 0x00,
        )
        assertNull(ServerPing.decodeFaviconPng("data:image/png;base64,${Base64.getEncoder().encodeToString(spoofed)}"))
    }

    @Test
    fun `SSRF validation blocks control chars, metadata IPs, and private SRV redirects while allowing explicit local servers`() {
        // Explicitly entered public and local/LAN addresses pass target validation
        assertEquals("play.example.com" to 25565, ServerPing.validateTarget("play.example.com", 25565))
        assertEquals("localhost" to 25565, ServerPing.validateTarget("localhost", 25565))
        assertEquals("192.168.1.50" to 25565, ServerPing.validateTarget("192.168.1.50", 25565))

        // Control chars, URL schemes, metadata IPs, and invalid ports are rejected
        val invalidHosts = listOf(
            "",
            "play.example.com\r\nEvil",
            "bad\u0000host",
            "-leadingdash.com",
            "http://play.example.com",
            "play.example.com/path",
            "user@play.example.com",
            "169.254.169.254",
            "0.0.0.0",
            "224.0.0.1",
        )
        for (bad in invalidHosts) {
            assertFailsWith<IOException>("Expected rejection for '$bad'") {
                ServerPing.validateTarget(bad, 25565)
            }
        }
        assertFailsWith<IOException> { ServerPing.validateTarget("play.example.com", 0) }
        assertFailsWith<IOException> { ServerPing.validateTarget("play.example.com", 70_000) }

        // Malicious SRV redirecting a public host into loopback/private IP must be blocked before opening socket
        var opened = false
        val evilSrvTransport = object : PingTransport {
            override fun resolveSrv(host: String) = SrvTarget("127.0.0.1", 6379)
            override fun open(host: String, port: Int, timeoutMs: Int): Socket {
                opened = true
                error("Socket must never be opened for blocked SRV target")
            }
        }
        assertFailsWith<IOException> {
            ServerPing.pingBlocking("evil.example.com", 25565, 3_500, evilSrvTransport)
        }
        assertTrue(!opened, "Socket must not be opened when SRV points to a private/loopback target")
    }

    @Test
    fun `full SLP handshake, status, and ping-pong exchange returns players, motd, and positive latency`() {
        val payload = """{"version":{"name":"§aPaper 1.21.4","protocol":769},"players":{"online":5,"max":50},""" +
            """"description":{"text":"§bWelcome §rHome"}}"""
        val statusPacket = ByteArrayOutputStream().also { out ->
            val body = ByteArrayOutputStream().also { body ->
                ServerPing.writeVarInt(body, 0x00)
                val jsonBytes = payload.toByteArray(StandardCharsets.UTF_8)
                ServerPing.writeVarInt(body, jsonBytes.size)
                body.write(jsonBytes)
            }.toByteArray()
            ServerPing.writeVarInt(out, body.size)
            out.write(body)
        }.toByteArray()

        // Interactive pipe: echo the client's Ping (0x01 + 8-byte token) back as Pong.
        val serverOut = java.io.PipedOutputStream()
        val clientIn = java.io.PipedInputStream(serverOut, 16 * 1024)
        val clientOut = java.io.PipedOutputStream()
        val serverIn = java.io.PipedInputStream(clientOut, 16 * 1024)

        val serverThread = Thread {
            runCatching {
                // Consume Handshake (0x00) and Status Request (0x00)
                repeat(2) {
                    val len = ServerPing.readVarInt(serverIn)
                    val buf = ByteArray(len)
                    ServerPing.readFully(serverIn, buf)
                }
                serverOut.write(statusPacket)
                serverOut.flush()

                // Read Ping (0x01 + 8-byte big-endian token) and echo Pong back
                val pingLen = ServerPing.readVarInt(serverIn)
                val pingBuf = ByteArray(pingLen)
                ServerPing.readFully(serverIn, pingBuf)
                val pingBody = ByteArrayInputStream(pingBuf)
                val pingId = ServerPing.readVarInt(pingBody)
                if (pingId == 0x01) {
                    val token = ServerPing.readLongBigEndian(pingBody)
                    Thread.sleep(5)
                    ServerPing.writePacket(serverOut) { p ->
                        ServerPing.writeVarInt(p, 0x01)
                        ServerPing.writeLongBigEndian(p, token)
                    }
                }
            }
        }.apply { isDaemon = true; start() }

        val transport = object : PingTransport {
            override fun resolveSrv(host: String): SrvTarget? = null
            override fun open(host: String, port: Int, timeoutMs: Int): Socket = object : Socket() {
                override fun getInputStream(): InputStream = clientIn
                override fun getOutputStream(): OutputStream = clientOut
                override fun close() {
                    runCatching { clientOut.close() }
                    runCatching { clientIn.close() }
                }
            }
        }

        val status = ServerPing.pingBlocking("localhost", 25565, 3_500, transport)
        serverThread.join(2_000)
        assertEquals("Paper 1.21.4", status.versionName)
        assertEquals(769, status.protocol)
        assertEquals(5, status.playersOnline)
        assertEquals(50, status.playersMax)
        assertEquals("Welcome Home", status.motd)
        assertTrue(status.latencyMs >= 1L, "Expected positive ping-pong latency, got ${status.latencyMs}")
    }

    @Test
    fun `server list persists bound instanceId and clears binding when instance is deleted`(@TempDir dir: Path) {
        val db = Database.openInMemory()
        try {
            val instanceService = InstanceService(db, dir.resolve("instances"))
            val serverList = ServerList(db)
            val inst = instanceService.create(InstanceDraft(name = "SMP 1.21.4", versionId = "1.21.4"))

            val saved = serverList.add(
                FavouriteServer(
                    name = "My SMP",
                    host = "smp.example.com",
                    port = 25565,
                    instanceId = inst.id,
                ),
            )
            assertEquals(inst.id, serverList.list().single { it.id == saved.id }.instanceId)

            // Deleting the instance clears the bound instance_id without deleting the server row.
            instanceService.delete(inst, deleteFiles = true)
            assertNull(serverList.list().single { it.id == saved.id }.instanceId)
        } finally {
            db.close()
        }
    }
}