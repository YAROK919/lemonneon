package com.lumen.launcher.instances

import com.lumen.launcher.db.Database
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

class MemoryRangeTest {

    @Test
    fun `detected physical memory yields a near-full ceiling`() {
        val totalMb = ocMemoryTotalMb()
        assertTrue(totalMb >= 1024, "physical RAM must be detected, got $totalMb")
        val ceiling = InstanceService.MEMORY_RESERVE_MB.let { reserve ->
            ((totalMb - reserve) / 256L * 256L).coerceAtLeast(2048L)
        }
        assertTrue(ceiling >= totalMb - 1280, "ceiling $ceiling is too far below $totalMb")
        assertTrue(ceiling <= totalMb, "ceiling $ceiling exceeds physical RAM $totalMb")
    }

    @Test
    fun `memory range uses the detected ceiling and is aligned`() {
        val totalMb = ocMemoryTotalMb()
        Database.openInMemory().use { db ->
            val range = InstanceService(db = db).memoryRange()
            assertEquals(1024, range.first)
            assertTrue(range.last >= 2048 && range.last <= totalMb, "range ${range.last} vs RAM $totalMb")
            assertEquals(0, range.last % 256)
            assertTrue(totalMb - range.last >= InstanceService.MEMORY_RESERVE_MB - 256)
        }
    }

    @Test
    fun `ceiling is aligned and leaves a reserve`() {
        val totalMb = ocMemoryTotalMb()
        val ceiling = (totalMb - InstanceService.MEMORY_RESERVE_MB) / 256L * 256L
        assertTrue(ceiling % 256 == 0L)
        assertTrue(totalMb - ceiling >= InstanceService.MEMORY_RESERVE_MB)
    }
}
