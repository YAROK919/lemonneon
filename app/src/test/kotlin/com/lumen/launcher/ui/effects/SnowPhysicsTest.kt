package com.lumen.launcher.ui.effects

import com.lumen.launcher.ui.theme.SnowDensity
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SnowPhysicsTest {

    @Test
    fun `one second of frames moves every flake down by the expected dp`() {
        for (density in SnowDensity.entries) {
            val flakes = buildFlakes(density)
            assertTrue(flakes.isNotEmpty())
            // 60 fps for exactly one second, with dt derived from nanoseconds.
            var seconds = 0f
            repeat(60) { seconds = advanceFlakes(seconds, 1_000_000_000L / 60L) }
            assertEquals(1f, seconds, 1e-5f)

            flakes.forEach { flake ->
                val before = flakePosition(flake, 0f)
                val after = flakePosition(flake, seconds)
                // A flake near the bottom wraps around during the second; compare unwrapped fall.
                val expectedDp = flake.speed * REFERENCE_HEIGHT_DP
                val rawDeltaDp = expectedDp
                val wrapped = flake.y0 + flake.speed > 1.12f
                val deltaDp = after.y - before.y + (if (wrapped) 1.12f else 0f)
                assertEquals(rawDeltaDp, deltaDp * REFERENCE_HEIGHT_DP, 1e-3f)
                assertTrue(expectedDp in 15f..100f, "unexpected speed $expectedDp dp/s")
                assertTrue(after.alpha in 0.35f..0.65f)
            }
        }
    }

    @Test
    fun `nanosecond steps and frame cap are applied consistently`() {
        assertEquals(0.05f, advanceFlakes(0f, 500_000_000L), 1e-6f)
        assertEquals(MAX_FRAME_NANOS / 1_000_000_000f, advanceFlakes(0f, 5_000_000_000L), 1e-6f)
        assertEquals(0f, advanceFlakes(0f, -1_000_000_000L), 1e-6f)
    }

    @Test
    fun `negative lateral drift wraps cleanly inside visible viewport band`() {
        val leftDrifter = Flake(
            x0 = 0.05f,
            y0 = 0.2f,
            diameterDp = 4f,
            speed = 0.05f,
            drift = -0.02f,
            sway = 0.01f,
            alpha = 0.5f,
            phase = 0f,
            twinkleRate = 1f,
        )
        for (sec in listOf(0f, 5f, 25f, 120f, 1000f)) {
            val pos = flakePosition(leftDrifter, sec)
            assertTrue(pos.x in -0.04f..1.04f, "x=${pos.x} out of bounds at t=$sec")
            assertTrue(pos.y in -0.06f..1.06f, "y=${pos.y} out of bounds at t=$sec")
        }
    }

    @Test
    fun `flakes spawn evenly across all four quadrants without corner clumping`() {
        for (density in SnowDensity.entries) {
            val flakes = buildFlakes(density)
            assertTrue(flakes.any { it.x0 < 0.5f && it.y0 < 0.5f }, "top-left empty for $density")
            assertTrue(flakes.any { it.x0 >= 0.5f && it.y0 < 0.5f }, "top-right empty for $density")
            assertTrue(flakes.any { it.x0 < 0.5f && it.y0 >= 0.5f }, "bottom-left empty for $density")
            assertTrue(flakes.any { it.x0 >= 0.5f && it.y0 >= 0.5f }, "bottom-right empty for $density")
        }
    }

    @Test
    fun `foreground snow layer stays subtle within 0_15 to 0_30 alpha across the whole window`() {
        for (density in SnowDensity.entries) {
            val flakes = buildForegroundFlakes(density)
            assertTrue(flakes.isNotEmpty())
            assertTrue(flakes.any { it.x0 < 0.5f && it.y0 < 0.5f })
            assertTrue(flakes.any { it.x0 >= 0.5f && it.y0 < 0.5f })
            assertTrue(flakes.any { it.x0 < 0.5f && it.y0 >= 0.5f })
            assertTrue(flakes.any { it.x0 >= 0.5f && it.y0 >= 0.5f })
            for (sec in listOf(0f, 1.5f, 12f)) {
                flakes.forEach { flake ->
                    val pos = foregroundFlakePosition(flake, sec)
                    assertTrue(pos.alpha in 0.15f..0.30f, "foreground alpha=${pos.alpha} out of [0.15, 0.30]")
                }
            }
        }
    }
}
