package com.lumen.launcher.servers

import com.lumen.launcher.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

/**
 * mDNS fallback for local worlds.
 *
 * The primary discovery path is the `224.0.2.60:4445` broadcast in [LanDiscovery]; this is only
 * reached when that finds nothing, because a multicast-blocking network usually blocks both. The
 * query is a single PTR for `_minecraft._tcp.local.`, and the answers are parsed just far enough
 * to recover the host name and the port from the SRV record Minecraft publishes beside it.
 *
 * Written against `java.net` only — the launcher is not allowed to add a dependency for one
 * screen — and the parser is a pure function over bytes, so it is unit-testable without a network.
 */
object MinecraftMdns {

    private val log = Log.get("MinecraftMdns")

    private val MDNS_GROUP: InetAddress = InetAddress.getByName("224.0.0.251")
    private const val MDNS_PORT = 5353
    private const val SERVICE_NAME = "_minecraft._tcp.local."

    /** mDNS record types used by the service announcements. */
    private const val TYPE_PTR = 12
    private const val TYPE_SRV = 33
    private const val TYPE_A = 1
    private const val TYPE_AAAA = 28

    /** Headers: transaction id, flags, QDCOUNT, ANCOUNT, NSCOUNT, ARCOUNT. */
    private const val HEADER_BYTES = 12
    private const val IN_CLASS = 0x8001.toShort()
    private const val CACHE_FLUSH = 0x8000.toShort()

    data class Service(val hostName: String, val port: Int)

    /**
     * Ask the network once; return whatever worlds answered within [waitMs].
     * Never throws: an unreachable network is an empty list, which the caller already knows how
     * to render.
     */
    suspend fun query(waitMs: Int = 1_200): List<Service> = withContext(Dispatchers.IO) {
        val socket = try {
            DatagramSocket().apply {
                broadcast = true
                soTimeout = waitMs.coerceIn(200, 10_000)
            }
        } catch (e: java.net.SocketException) {
            log.warn("mDNS недоступен: {}", e.message)
            return@withContext emptyList()
        }

        try {
            val query = buildQuery(SERVICE_NAME)
            socket.send(DatagramPacket(query, query.size, MDNS_GROUP, MDNS_PORT))

            val deadline = System.currentTimeMillis() + waitMs
            val names = LinkedHashSet<String>()
            val services = LinkedHashMap<String, Service>()
            while (System.currentTimeMillis() < deadline) {
                val buffer = ByteArray(4_096)
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.soTimeout = (deadline - System.currentTimeMillis()).toInt().coerceAtLeast(1)
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    break
                } catch (e: java.io.IOException) {
                    log.warn("Ошибка приёма mDNS: {}", e.message)
                    break
                }
                parseResponse(packet.data, packet.length).let { parsed ->
                    names += parsed.ptrs
                    parsed.srvs.forEach { (host, port) -> services[host] = Service(host, port) }
                    parsed.addresses.forEach { (host, address) -> addressOf[host] = address }
                }
            }
            services.values.toList()
        } finally {
            socket.close()
        }
    }

    /** Raw addresses learnt from A records, so a caller can ping the world directly. */
    private val addressOf = LinkedHashMap<String, InetAddress>()

    // -- packet building -----------------------------------------------------

    /**
     * A standard mDNS query: one question, no unicast bit (a responder may answer normally).
     */
    fun buildQuery(name: String): ByteArray {
        val buffer = ByteBuffer.allocate(512)
        buffer.putShort(0)              // id
        buffer.putShort(0)              // flags: standard query
        buffer.putShort(1)              // one question
        buffer.putShort(0)              // no answers
        buffer.putShort(0)              // no authority records
        buffer.putShort(0)              // no additional records
        writeName(buffer, name)
        buffer.putShort(TYPE_PTR.toShort())
        buffer.putShort(IN_CLASS)
        val bytes = ByteArray(buffer.position())
        buffer.flip()
        buffer.get(bytes)
        return bytes
    }

    /** Encode a dotted name as DNS labels, terminated by the root label. */
    private fun writeName(buffer: ByteBuffer, name: String) {
        for (label in name.split('.')) {
            if (label.isEmpty()) continue
            val bytes = label.toByteArray(StandardCharsets.US_ASCII)
            buffer.put(bytes.size.toByte())
            buffer.put(bytes)
        }
        buffer.put(0)
    }

    // -- packet parsing ------------------------------------------------------

    /** What one response yielded. */
    data class Answer(
        val ptrs: Set<String> = emptySet(),
        val srvs: Map<String, Int> = emptyMap(),
        val addresses: Map<String, InetAddress> = emptyMap(),
    )

    /**
     * Parse an mDNS response.
     *
     * Only the resource records are walked; the question section is skipped, which needs the DNS
     * name parser because of the compression pointers. Anything that does not decode turns the
     * whole packet into an empty answer rather than an exception: a malformed packet on a shared
     * network is a fact of life, and one bad world must not abort the sweep.
     */
    fun parseResponse(data: ByteArray, length: Int): Answer {
        if (length < HEADER_BYTES) return Answer()
        val buffer = ByteBuffer.wrap(data, 0, length)
        buffer.position(HEADER_BYTES)

        val questions = buffer.short.toUShort()
        val answers = buffer.short.toUShort()
        val names = LinkedHashSet<String>()
        val srvs = LinkedHashMap<String, Int>()
        val addresses = LinkedHashMap<String, InetAddress>()

        repeat(questions) {
            skipName(buffer)
            buffer.position(buffer.position() + 4)
        }

        repeat(answers) {
            val name = readName(buffer) ?: return Answer()
            if (buffer.remaining() < 10) return Answer()
            val type = buffer.short.toUShort().toInt()
            // Class and TTL; the class carries the cache-flush bit that mDNS sets.
            buffer.short
            buffer.int
            val dataLength = buffer.short.toUShort().toInt()
            val start = buffer.position()
            if (dataLength < 0 || buffer.remaining() < dataLength) return Answer()
            when (type) {
                TYPE_PTR -> readName(buffer)?.let { names += it }
                TYPE_SRV -> {
                    buffer.position(start + 6) // priority, weight, port
                    val port = buffer.short.toUShort().toInt()
                    val host = readName(buffer)
                    if (host != null && port in 1..65535) srvs[host] = port
                }

                TYPE_A, TYPE_AAAA -> {
                    val bytes = ByteArray(dataLength.coerceAtMost(16))
                    buffer.position(start)
                    buffer.get(bytes)
                    readName(buffer)
                    runCatching { InetAddress.getByAddress(bytes) }
                        .getOrNull()
                        ?.let { addresses[name] = it }
                }

                else -> Unit
            }
            buffer.position((start + dataLength).coerceAtMost(length))
        }

        return Answer(ptrs = names, srvs = srvs, addresses = addresses)
    }

    private fun Short.toUShort(): Int = this.toInt() and 0xFFFF

    /** Read a DNS name, following compression pointers inside the same packet. */
    private fun readName(buffer: ByteBuffer): String? {
        val builder = StringBuilder()
        var position = buffer.position()
        var jumps = 0
        var jumped = false
        val data = buffer.array()
        val limit = buffer.limit()

        while (position < limit) {
            val length = data[position].toInt() and 0xFF
            if (length == 0) {
                position++
                if (!jumped) buffer.position(position)
                break
            }
            if (length and 0xC0 == 0xC0) {
                if (position + 1 >= limit) return null
                val pointer = ((length and 0x3F) shl 8) or (data[position + 1].toInt() and 0xFF)
                if (!jumped) buffer.position(position + 2)
                jumped = true
                position = pointer
                if (++jumps > 64) return null
                continue
            }
            position++
            if (position + length > limit) return null
            builder.append(String(data, position, length, StandardCharsets.US_ASCII)).append('.')
            position += length
        }
        val name = builder.toString().trimEnd('.')
        return name.ifEmpty { null }
    }

    private fun skipName(buffer: ByteBuffer) {
        while (true) {
            if (buffer.remaining() < 1) return
            val length = (buffer.get().toInt() and 0xFF)
            when {
                length == 0 -> return
                length and 0xC0 == 0xC0 -> {
                    if (buffer.remaining() < 1) return
                    buffer.get()
                    return
                }

                else -> buffer.position(buffer.position() + length)
            }
        }
    }
}