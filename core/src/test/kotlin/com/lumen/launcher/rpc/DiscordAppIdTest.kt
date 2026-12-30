package com.lumen.launcher.rpc

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Regression tests for [isDiscordApplicationId] and [discordApplicationId].
 *
 * These pin the behaviour that decides whether Rich Presence reaches Discord at all, and the
 * three real-world shapes the field produces while someone types the id by hand.
 */
class DiscordAppIdTest {

    /** A real application id, kept as a fixed vector: Discord issues 17–20 digit snowflakes. */
    private val lumen = "1576318090688340279"

    @Test
    fun `a real Discord application id is accepted`() {
        assertTrue(isDiscordApplicationId(lumen), "a genuine snowflake must validate")
    }

    @Test
    fun `the saved id wins over the environment`() {
        val saved = "1".repeat(18)
        val fromEnvironment = "2".repeat(18)
        assertEquals(
            saved,
            discordApplicationId(saved, mapOf("LUMEN_DISCORD_CLIENT_ID" to fromEnvironment)),
        )
    }

    @Test
    fun `a half-typed saved id falls through to the environment`() {
        val fromEnvironment = "2".repeat(18)
        assertEquals(
            fromEnvironment,
            discordApplicationId("1576", mapOf("LUMEN_DISCORD_CLIENT_ID" to " $fromEnvironment ")),
        )
    }

    @Test
    fun `nothing configured is an empty id, never a bundled default`() {
        assertEquals("", discordApplicationId(null, emptyMap()))
        assertEquals("", discordApplicationId("", emptyMap()))
        assertEquals("", discordApplicationId("   ", mapOf("LUMEN_DISCORD_CLIENT_ID" to "")))
    }

    @Test
    fun `snowflake bounds are inclusive`() {
        assertTrue(isDiscordApplicationId("1".repeat(17)))
        assertTrue(isDiscordApplicationId("1".repeat(20)))
        assertFalse(isDiscordApplicationId("1".repeat(16)), "too short for a snowflake")
        assertFalse(isDiscordApplicationId("1".repeat(21)), "too long for a snowflake")
    }

    @Test
    fun `half-typed prefixes of the real id are rejected`() {
        // This is the case that made a saved id silently vanish: the settings field saves on
        // every keystroke, so a too-short id must never be mistaken for a working one.
        listOf("", "1", "15", "157", "1576", "1576318090688340").forEach {
            assertFalse(isDiscordApplicationId(it), "a prefix of length ${it.length} must be rejected")
        }
        // The 17- and 18-digit prefixes are deliberately *not* in the rejected list: they are
        // whole snowflakes in their own right, and rejecting them would break a user whose
        // registered Discord application simply has a shorter id than Lumen's.
        assertTrue(isDiscordApplicationId("15763180906883402"), "17-digit prefix is a valid snowflake")
        assertTrue(isDiscordApplicationId("157631809068834027"), "18-digit prefix is a valid snowflake")
    }

    @Test
    fun `the full id survives surrounding whitespace`() {
        // The read path trims before storing; the validator must accept the trimmed form.
        assertTrue(isDiscordApplicationId(lumen.trim()))
        assertTrue(isDiscordApplicationId(" $lumen "))
    }

    @Test
    fun `non-digits and junk are rejected`() {
        listOf(
            "abcdefghijklmnopq", // letters
            "0x1234567890abcdef",
            "157631809068834027a",
            "1576318090688340-79",
            "application id ",
            "1576318090688340279.0",
        ).forEach { value ->
            assertFalse(isDiscordApplicationId(value), "must be rejected: $value")
        }
    }

    @Test
    fun `blank never reaches the pipe`() {
        assertFalse(isDiscordApplicationId(""))
        assertFalse(isDiscordApplicationId("   "))
    }
}