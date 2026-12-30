package com.lumen.launcher.servers

import com.lumen.launcher.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets

/** One world announced on the local network, as the launcher shows it. */
data class LanWorld(
    val motd: String,
    val host: String,
    val port: Int,
    val address: InetAddress?,
)

/**
 * Local-network server discovery, the way Minecraft's own multiplayer screen does it.
 *
 * The client sends `[MOTD]host[/host][port]` as a UDP broadcast on `224.0.2.60:4445` and every open
 * world on the same subnet answers with its MOTD and port. The socket is closed on every exit path
 * and the receive loop is bounded, so a network that never answers costs one timeout, not a hang.
 *
 * This is the primary mechanism. mDNS (`_minecraft._tcp.local.`) is only reached if the broadcast
 * finds nothing, because a network that blocks multicast also typically blocks it — but a
 * Bonjour-advertised world on a network without broadcast is a real case worth one more attempt.
 */
object LanDiscovery {

    private val log = Log.get("LanDiscovery")

    const val MOTD_MARKER = "[MOTD]"
    private const val PORT_MARKER = "[/PORT]"
    private const val RECEIVE_BUFFER = 2048
    private const val COLLECT_MS = 1_500L

    /**
     * Broadcast a request and collect the worlds that answer within [collectMs].
     *
     * Multicast can be unavailable (some VPNs and Wi-Fi clients refuse it), which throws on
     * [MulticastSocket.joinGroup]; that is not an error the user can act on, so it degrades to an
     * empty list and the caller shows the "ничего не найдено" state with its manual-add path.
     */
    suspend fun scan(collectMs: Long = COLLECT_MS): List<LanWorld> = withContext(Dispatchers.IO) {
        val socket = try {
            MulticastSocket().apply {
                soTimeout = collectMs.toInt().coerceIn(500, 10_000)
                broadcast = true
            }
        } catch (e: java.net.SocketException) {
            log.warn("Локальная сеть недоступна (multicast): {}", e.message)
            return@withContext emptyList()
        }

        try {
            val group = try {
                InetAddress.getByName(ServerList.LAN_MULTICAST_ADDRESS)
            } catch (e: java.net.UnknownHostException) {
                log.warn("Неизвестный multicast-адрес: {}", e.message)
                return@withContext emptyList()
            }
            runCatching { socket.joinGroup(group) }
                .onFailure { log.warn("Не удалось войти в multicast-группу: {}", it.message) }

            val request = ServerList.LAN_MULTICAST_ADDRESS + ServerList.LAN_PORT.toString()
            val payload = request.toByteArray(StandardCharsets.UTF_8)
            socket.send(
                DatagramPacket(payload, payload.size, group, ServerList.LAN_PORT),
            )

            val deadline = System.currentTimeMillis() + collectMs
            val found = LinkedHashMap<String, LanWorld>()
            while (System.currentTimeMillis() < deadline) {
                val buffer = ByteArray(RECEIVE_BUFFER)
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.soTimeout = (deadline - System.currentTimeMillis()).toInt().coerceAtLeast(1)
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    break
                } catch (e: java.io.IOException) {
                    log.warn("Ошибка приёма ответа локальной сети: {}", e.message)
                    break
                }
                parseAnnouncement(String(packet.data, 0, packet.length, StandardCharsets.UTF_8), packet.address)
                    ?.let { world -> found[world.address()] = world }
            }
            found.values.toList()
        } finally {
            runCatching { socket.leaveGroup(InetAddress.getByName(ServerList.LAN_MULTICAST_ADDRESS)) }
            socket.close()
        }
    }

    private fun LanWorld.address(): String = "$host:$port"

    /**
     * Broadcast first, mDNS if nothing answered.
     *
     * The fallback is a separate mechanism (PTR for `_minecraft._tcp.local.`), not a retry of the
     * same broadcast: a network can drop multicast packets to `224.0.2.60` while still delivering
     * those to `224.0.0.251`. A world found that way is reported with the port its SRV record
     * publishes, which is the port the game itself would connect to.
     */
    suspend fun scanWithFallback(): List<LanWorld> {
        val broadcast = scan()
        if (broadcast.isNotEmpty()) return broadcast
        val announced = MinecraftMdns.query()
        return announced.map { service ->
            LanWorld(
                motd = "Мир в локальной сети (mDNS)",
                host = service.hostName,
                port = service.port,
                address = null,
            )
        }
    }

    /**
     * Parse one announcement: `[MOTD]text[/MOTD][PORT]1234[/PORT]`, or the shorter
     * `[MOTD]text[/MOTD]host:port` form some proxies still send.
     */
    fun parseAnnouncement(message: String, source: InetAddress?): LanWorld? {
        val text = message.trim()
        if (!text.startsWith(MOTD_MARKER)) return null
        val body = text.removePrefix(MOTD_MARKER)

        val motd = if (body.contains("[/MOTD]")) {
            body.substringBefore("[/MOTD]")
        } else {
            body.substringBefore(PORT_MARKER)
        }.ifBlank { "Мир локальной сети" }

        var host = source?.hostAddress ?: return null
        var port = ServerList.LAN_PORT
        when {
            body.contains(PORT_MARKER) -> {
                val between = body.substringAfter(PORT_MARKER).substringBefore("[/PORT]")
                between.toIntOrNull()?.takeIf { it in 1..65535 }?.let { port = it }
            }

            else -> {
                val tail = body.substringAfter("[/MOTD]", "").trim()
                if (tail.contains(':')) {
                    val candidatePort = tail.substringAfterLast(':').toIntOrNull()
                    if (candidatePort != null && candidatePort in 1..65535) {
                        port = candidatePort
                        tail.substringBeforeLast(':').takeIf { it.isNotBlank() }?.let { host = it }
                    }
                }
            }
        }
        return LanWorld(motd = motd.trim(), host = host, port = port, address = source)
    }
}