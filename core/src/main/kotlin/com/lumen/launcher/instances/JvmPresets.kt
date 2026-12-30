package com.lumen.launcher.instances

import java.nio.file.Path

/** Curated garbage-collector argument presets selectable globally or per instance. */
enum class JvmPreset(val token: String) {
    STANDARD("standard"),
    AIKAR_G1GC("aikar_g1gc"),
    ZGC("zgc"),
    ;

    companion object {
        fun fromToken(raw: String?): JvmPreset =
            entries.firstOrNull { it.token.equals(raw?.trim(), ignoreCase = true) } ?: STANDARD
    }
}

/** Outcome of applying or validating a [JvmPreset] against a specific Java major version. */
data class JvmPresetResolution(
    val requestedPreset: JvmPreset,
    val effectivePreset: JvmPreset,
    val jvmArgs: List<String>,
    val fellBackFromZgc: Boolean,
    val javaMajor: Int,
)

/**
 * Manages curated JVM GC presets (`Standard`, `Aikar's G1GC`, and `Generational ZGC`) and
 * enforces safe fallback from ZGC to G1GC whenever the target runtime is older than Java 21.
 */
object JvmPresets {

    const val MIN_ZGC_JAVA_MAJOR = 21

    val AIKAR_FLAGS: List<String> = listOf(
        "-XX:+UnlockExperimentalVMOptions",
        "-XX:+UseG1GC",
        "-XX:+ParallelRefProcEnabled",
        "-XX:MaxGCPauseMillis=200",
        "-XX:+DisableExplicitGC",
        "-XX:+AlwaysPreTouch",
        "-XX:G1NewSizePercent=30",
        "-XX:G1MaxNewSizePercent=40",
        "-XX:G1HeapRegionSize=8M",
        "-XX:G1ReservePercent=20",
        "-XX:G1HeapWastePercent=5",
        "-XX:G1MixedGCCountTarget=4",
        "-XX:InitiatingHeapOccupancyPercent=15",
        "-XX:G1MixedGCLiveThresholdPercent=90",
        "-XX:G1RSetUpdatingPauseTimePercent=5",
        "-XX:SurvivorRatio=32",
        "-XX:+PerfDisableSharedMem",
        "-XX:MaxTenuringThreshold=1",
    )

    val ZGC_FLAGS: List<String> = listOf(
        "-XX:+UnlockExperimentalVMOptions",
        "-XX:+IgnoreUnrecognizedVMOptions",
        "-XX:+UseZGC",
        "-XX:+ZGenerational",
        "-XX:+DisableExplicitGC",
        "-XX:+AlwaysPreTouch",
        "-XX:+PerfDisableSharedMem",
    )

    private val MANAGED_GC_PREFIXES = listOf(
        "-XX:+UseG1GC",
        "-XX:+UseZGC",
        "-XX:+ZGenerational",
        "-XX:-ZGenerational",
        "-XX:+UnlockExperimentalVMOptions",
        "-XX:+IgnoreUnrecognizedVMOptions",
        "-XX:+ParallelRefProcEnabled",
        "-XX:MaxGCPauseMillis=",
        "-XX:+DisableExplicitGC",
        "-XX:+AlwaysPreTouch",
        "-XX:G1NewSizePercent=",
        "-XX:G1MaxNewSizePercent=",
        "-XX:G1HeapRegionSize=",
        "-XX:G1ReservePercent=",
        "-XX:G1HeapWastePercent=",
        "-XX:G1MixedGCCountTarget=",
        "-XX:InitiatingHeapOccupancyPercent=",
        "-XX:G1MixedGCLiveThresholdPercent=",
        "-XX:G1RSetUpdatingPauseTimePercent=",
        "-XX:SurvivorRatio=",
        "-XX:+PerfDisableSharedMem",
        "-XX:MaxTenuringThreshold=",
    )

    fun flagsFor(preset: JvmPreset): List<String> = when (preset) {
        JvmPreset.STANDARD -> emptyList()
        JvmPreset.AIKAR_G1GC -> AIKAR_FLAGS
        JvmPreset.ZGC -> ZGC_FLAGS
    }

    /** True when [jvmArgs] requests the ZGC collector. */
    fun usesZgc(jvmArgs: List<String>): Boolean =
        jvmArgs.any { it.equals("-XX:+UseZGC", ignoreCase = true) || it.equals("-XX:+ZGenerational", ignoreCase = true) }

    /** Detect which preset [jvmArgs] currently corresponds to, or `null` for custom GC flags. */
    fun detect(jvmArgs: List<String>): JvmPreset? {
        val cleaned = jvmArgs.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return JvmPreset.STANDARD
        if (usesZgc(cleaned)) return JvmPreset.ZGC
        if (cleaned.any { it.equals("-XX:+UseG1GC", ignoreCase = true) }) {
            return JvmPreset.AIKAR_G1GC
        }
        val hasOtherGc = cleaned.any {
            it.startsWith("-XX:+Use", ignoreCase = true) && it.endsWith("GC", ignoreCase = true)
        }
        return if (hasOtherGc) null else JvmPreset.STANDARD
    }

    /**
     * Apply [preset] on top of [currentArgs] (preserving non-GC user flags such as `-Dfoo=bar`),
     * automatically falling back from [JvmPreset.ZGC] to [JvmPreset.AIKAR_G1GC] when [javaMajor] < 21.
     */
    fun applyPreset(
        preset: JvmPreset,
        currentArgs: List<String> = emptyList(),
        javaMajor: Int = MIN_ZGC_JAVA_MAJOR,
    ): JvmPresetResolution {
        val preservedCustom = stripManagedFlags(currentArgs)
        val needFallback = preset == JvmPreset.ZGC && javaMajor < MIN_ZGC_JAVA_MAJOR
        val effective = if (needFallback) JvmPreset.AIKAR_G1GC else preset
        val combined = flagsFor(effective) + preservedCustom
        return JvmPresetResolution(
            requestedPreset = preset,
            effectivePreset = effective,
            jvmArgs = combined,
            fellBackFromZgc = needFallback,
            javaMajor = javaMajor,
        )
    }

    /**
     * Validate an instance's saved [jvmArgs] right before spawning Java with [actualJavaMajor],
     * falling back from ZGC to Aikar's G1GC if the resolved runtime is older than Java 21.
     */
    fun resolveForLaunch(jvmArgs: List<String>, actualJavaMajor: Int): JvmPresetResolution {
        if (!usesZgc(jvmArgs)) {
            val detected = detect(jvmArgs) ?: JvmPreset.STANDARD
            return JvmPresetResolution(
                requestedPreset = detected,
                effectivePreset = detected,
                jvmArgs = jvmArgs,
                fellBackFromZgc = false,
                javaMajor = actualJavaMajor,
            )
        }
        if (actualJavaMajor >= MIN_ZGC_JAVA_MAJOR) {
            return JvmPresetResolution(
                requestedPreset = JvmPreset.ZGC,
                effectivePreset = JvmPreset.ZGC,
                jvmArgs = jvmArgs,
                fellBackFromZgc = false,
                javaMajor = actualJavaMajor,
            )
        }
        return applyPreset(JvmPreset.ZGC, jvmArgs, actualJavaMajor)
    }

    /**
     * Infer the target Java major version from a probed runtime version, an explicit `javaPath`,
     * or the Minecraft [gameVersion] when no runtime has been probed yet.
     */
    fun inferJavaMajor(
        gameVersion: String?,
        javaPath: Path? = null,
        probedMajor: Int? = null,
    ): Int {
        if (probedMajor != null && probedMajor > 0) return probedMajor

        if (javaPath != null) {
            parseJavaMajorFromPath(javaPath.toString())?.let { return it }
        }

        val ver = gameVersion?.trim().orEmpty()
        if (ver.isEmpty()) return MIN_ZGC_JAVA_MAJOR

        // Snapshot format: e.g. 24w14a -> year 24, week 14 (Java 21 started in 24w14a / 1.20.5).
        val snapMatch = Regex("""^(\d{2})w(\d{2})[a-z]$""", RegexOption.IGNORE_CASE).matchEntire(ver)
        if (snapMatch != null) {
            val year = snapMatch.groupValues[1].toIntOrNull() ?: 24
            val week = snapMatch.groupValues[2].toIntOrNull() ?: 14
            return when {
                year > 24 || (year == 24 && week >= 14) -> 21
                year > 21 || (year == 21 && week >= 37) -> 17
                year == 21 && week >= 19 -> 16
                else -> 8
            }
        }

        // Standard release format: 1.<minor> or 1.<minor>.<patch> (or future 26.x).
        val releaseParts = ver.substringBefore('-').split('.')
        val first = releaseParts.getOrNull(0)?.toIntOrNull()
        val second = releaseParts.getOrNull(1)?.toIntOrNull() ?: 0
        val third = releaseParts.getOrNull(2)?.toIntOrNull() ?: 0
        if (first != null) {
            if (first >= 2) return 21
            if (first == 1) {
                return when {
                    second >= 21 -> 21
                    second == 20 && third >= 5 -> 21
                    second in 18..20 -> 17
                    second == 17 -> 16
                    else -> 8
                }
            }
        }

        return MIN_ZGC_JAVA_MAJOR
    }

    internal fun parseJavaMajorFromPath(rawPath: String): Int? {
        val normalized = rawPath.replace('\\', '/').lowercase()
        Regex("""(?:java|jdk|jre|temurin|zulu|corretto|graalvm)[-_/\s]*1\.8(?:\D|$)""").find(normalized)?.let {
            return 8
        }
        val match = Regex("""(?:java|jdk|jre|temurin|zulu|corretto|graalvm)[-_/\s]*(\d{1,2})(?:\D|$)""")
            .findAll(normalized)
            .lastOrNull()
        val parsed = match?.groupValues?.get(1)?.toIntOrNull()
        return parsed?.takeIf { it in 6..30 }
    }

    private fun stripManagedFlags(args: List<String>): List<String> =
        args.map { it.trim() }
            .filter { token ->
                val isOtherGcSelector = (token.startsWith("-XX:+Use", ignoreCase = true) ||
                    token.startsWith("-XX:-Use", ignoreCase = true)) &&
                    token.endsWith("GC", ignoreCase = true)
                token.isNotEmpty() && !isOtherGcSelector && MANAGED_GC_PREFIXES.none { prefix ->
                    if (prefix.endsWith("=")) {
                        token.startsWith(prefix, ignoreCase = true)
                    } else {
                        token.equals(prefix, ignoreCase = true)
                    }
                }
            }
}
