package com.lumen.launcher.rpc

import com.lumen.launcher.updater.ReleaseConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class DiscordRpcServiceTest {

    private val validClientId = "1576318090688340279"

    @Test
    fun `encodes and decodes binary handshake frame with little endian header`() {
        val frame = DiscordRpc.encodeHandshakeFrame(validClientId)
        val header = ByteBuffer.wrap(frame, 0, DiscordRpc.HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(DiscordRpc.opHandshake, header.int)
        val declaredLength = header.int
        assertEquals(frame.size - DiscordRpc.HEADER_SIZE, declaredLength)

        val (op, payload) = DiscordRpc.decodeFrame(frame)
        assertEquals(DiscordRpc.opHandshake, op)
        val parsed = Json.parseToJsonElement(payload).jsonObject
        assertEquals("1", parsed["v"]!!.jsonPrimitive.content)
        assertEquals(validClientId, parsed["client_id"]!!.jsonPrimitive.content)
    }

    @Test
    fun `encodes SET_ACTIVITY frame converting epoch ms to seconds`() {
        val startMs = 1_767_000_000_000L
        val frame = DiscordRpc.encodeActivityFrame(
            pid = 4242L,
            state = "In Lumen Launcher menu",
            details = "Playing Survival • Fabric 1.21.4",
            startTimestamp = startMs,
            largeImageKey = "lumen_logo",
            largeImageText = "Lumen Launcher",
            nonce = "test-nonce-1",
        )
        val (op, payload) = DiscordRpc.decodeFrame(frame)
        assertEquals(DiscordRpc.opFrame, op)
        val root = Json.parseToJsonElement(payload).jsonObject
        assertEquals("SET_ACTIVITY", root["cmd"]!!.jsonPrimitive.content)
        assertEquals("test-nonce-1", root["nonce"]!!.jsonPrimitive.content)
        val args = root["args"]!!.jsonObject
        assertEquals(4242L, args["pid"]!!.jsonPrimitive.long)
        val activity = args["activity"]!!.jsonObject
        assertEquals("Playing Survival • Fabric 1.21.4", activity["details"]!!.jsonPrimitive.content)
        assertEquals("In Lumen Launcher menu", activity["state"]!!.jsonPrimitive.content)
        assertEquals(startMs / 1000L, activity["timestamps"]!!.jsonObject["start"]!!.jsonPrimitive.long)
    }

    @Test
    fun `release config resolves discord client id with priority order`() {
        val propId = "1".repeat(18)
        val envId = "2".repeat(18)
        val storedId = "3".repeat(18)
        assertEquals(storedId, ReleaseConfig.discordClientId(storedOverride = storedId, property = propId, env = envId))
        assertEquals(propId, ReleaseConfig.discordClientId(storedOverride = "", property = propId, env = envId))
        assertEquals(envId, ReleaseConfig.discordClientId(storedOverride = "123", property = "", env = envId))
        assertEquals("", ReleaseConfig.discordClientId(storedOverride = "", property = "", env = ""))
    }

    @Test
    fun `service stays dormant silently when client id is empty`() {
        var factoryCalls = 0
        val service = DiscordRpcService(
            clientIdProvider = { "" },
            rpcFactory = { id ->
                factoryCalls++
                DiscordRpc(id)
            },
        )
        assertFalse(service.updateMenuPresence("In Lumen Launcher menu", "Home"))
        assertFalse(service.updateGamePresence("Playing Pack", "Minecraft", System.currentTimeMillis()))
        assertEquals(0, factoryCalls)
        service.close()
        assertTrue(true)
    }
}
