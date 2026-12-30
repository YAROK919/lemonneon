package com.lumen.launcher.instances

import java.lang.management.ManagementFactory

/** Calculated RAM bounds and optimal heap allocation for a system and modpack size. */
data class MemoryRecommendation(
    val totalPhysicalMb: Long,
    val systemReserveMb: Int,
    val minRecommendedMb: Int,
    val maxRecommendedMb: Int,
    val optimalMb: Int,
    val modCount: Int,
) {
    val minGbText: String get() = MemoryAdvisor.formatGb(minRecommendedMb)
    val maxGbText: String get() = MemoryAdvisor.formatGb(maxRecommendedMb)
    val totalGbText: String get() = MemoryAdvisor.formatGb(totalPhysicalMb.toInt())

    /** Formatted range label such as `4-6` or `3.5-6` (without unit suffix). */
    val zoneGbRangeText: String
        get() = if (minRecommendedMb == maxRecommendedMb) {
            maxGbText
        } else {
            "$minGbText–$maxGbText"
        }
}

/**
 * Pure physical-RAM detector and heap recommender.
 *
 * Uses the standard [ManagementFactory.getOperatingSystemMXBean] API exclusively (no JNA or native
 * libraries) and always leaves at least 2-4 GiB of headroom for the operating system.
 */
object MemoryAdvisor {

    const val DEFAULT_FALLBACK_RAM_MB = 8192L
    const val STEP_MB = 512

    /**
     * Detect physical host RAM in MiB via standard `OperatingSystemMXBean` without native calls.
     */
    fun detectPhysicalRamMb(): Long {
        val bean = runCatching { ManagementFactory.getOperatingSystemMXBean() }.getOrNull()
            ?: return DEFAULT_FALLBACK_RAM_MB

        val directBytes = (bean as? com.sun.management.OperatingSystemMXBean)
            ?.totalMemorySize
            ?.takeIf { it > 0L }
        if (directBytes != null) {
            return (directBytes / (1024L * 1024L)).coerceAtLeast(1024L)
        }

        // Reflective fallback for JVMs exposing OperatingSystemMXBean methods under non-default modules.
        for (methodName in listOf("getTotalMemorySize", "getTotalPhysicalMemorySize")) {
            val reflected = runCatching {
                val method = bean.javaClass.getMethod(methodName)
                method.isAccessible = true
                (method.invoke(bean) as? Number)?.toLong()
            }.getOrNull()
            if (reflected != null && reflected > 0L) {
                return (reflected / (1024L * 1024L)).coerceAtLeast(1024L)
            }
        }

        return DEFAULT_FALLBACK_RAM_MB
    }

    /**
     * Compute the recommended RAM zone and optimal single-click allocation for [totalPhysicalMb]
     * and [modCount] enabled mods, always preserving 2-4 GiB for the OS on machines >= 3 GiB.
     */
    fun recommend(
        totalPhysicalMb: Long = detectPhysicalRamMb(),
        modCount: Int = 0,
        sliderRange: IntRange? = null,
        stepMb: Int = STEP_MB,
    ): MemoryRecommendation {
        val safeTotal = totalPhysicalMb.coerceAtLeast(2048L)
        val safeStep = stepMb.coerceAtLeast(256)
        val safeMods = modCount.coerceAtLeast(0)

        val reserveMb = when {
            safeTotal >= 14_336L -> 4096 // 16+ GiB RAM -> 4 GiB OS reserve
            safeTotal >= 10_240L -> 3072 // 10-12 GiB RAM -> 3 GiB OS reserve
            safeTotal >= 3_072L -> 2048  // 4-8 GiB RAM -> 2 GiB OS reserve
            else -> (safeTotal - 1024L).coerceAtLeast(512L).toInt()
        }

        val rawAvailable = (safeTotal - reserveMb).coerceAtLeast(1024L)
        var ceilingMb = ((rawAvailable / safeStep) * safeStep).coerceIn(1024L, 32_768L).toInt()
        if (sliderRange != null) {
            ceilingMb = ceilingMb.coerceIn(sliderRange.first, sliderRange.last)
        }
        val floorMb = sliderRange?.first?.coerceAtLeast(1024) ?: 1024

        val (desiredMin, desiredOptimal, desiredMax) = when {
            safeMods == 0 -> Triple(
                2048,
                if (safeTotal >= 12_288L) 4096 else 3072,
                4096,
            )
            safeMods <= 35 -> Triple(3072, 4096, 6144)
            safeMods <= 100 -> Triple(4096, 6144, 8192)
            safeMods <= 200 -> Triple(6144, 8192, 10_240)
            else -> Triple(8192, 10_240, 12_288)
        }

        val maxRecommended = alignDown(minOf(desiredMax, ceilingMb), safeStep).coerceAtLeast(floorMb)
        val minCandidate = minOf(desiredMin, (maxRecommended - safeStep).coerceAtLeast(floorMb))
        val minRecommended = alignDown(minCandidate, safeStep).coerceIn(floorMb, maxRecommended)
        val optimal = alignDown(desiredOptimal.coerceIn(minRecommended, maxRecommended), safeStep)
            .coerceIn(minRecommended, maxRecommended)

        return MemoryRecommendation(
            totalPhysicalMb = safeTotal,
            systemReserveMb = reserveMb,
            minRecommendedMb = minRecommended,
            maxRecommendedMb = maxRecommended,
            optimalMb = optimal,
            modCount = safeMods,
        )
    }

    /** Format MiB as clean GiB text (`4096` -> `"4"`, `3584` -> `"3.5"`). */
    fun formatGb(memoryMb: Int): String {
        val gb = memoryMb / 1024.0
        val roundedHalf = kotlin.math.round(gb * 2.0) / 2.0
        return if (roundedHalf % 1.0 == 0.0) {
            roundedHalf.toInt().toString()
        } else {
            String.format(java.util.Locale.US, "%.1f", roundedHalf)
        }
    }

    private fun alignDown(value: Int, step: Int): Int =
        if (value <= 0) 0 else (value / step) * step
}
