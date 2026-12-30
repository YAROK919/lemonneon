package com.lumen.launcher.util

/**
 * Centralised OS gate. Windows 10/11 only — the launcher refuses to start anywhere else
 * with a clear, actionable message. Every other module asks this object; nobody re-checks
 * `os.name` on their own.
 */
object Platform {

    enum class Family { WINDOWS, MACOS, LINUX, UNKNOWN }

    val family: Family = detect()

    val isWindows: Boolean get() = family == Family.WINDOWS

    val osName: String get() = System.getProperty("os.name") ?: "unknown"

    val osArch: String get() = System.getProperty("os.arch") ?: "unknown"

    private fun detect(): Family {
        val name = (System.getProperty("os.name") ?: "").lowercase()
        return when {
            name.contains("win") -> Family.WINDOWS
            name.contains("mac") || name.contains("darwin") -> Family.MACOS
            name.contains("nux") || name.contains("nix") || name.contains("aix") -> Family.LINUX
            else -> Family.UNKNOWN
        }
    }

    /**
     * Throws [UnsupportedPlatformException] unless running on Windows.
     * Called once during bootstrap; the UI can also call it to render a refusal screen.
     */
    fun requireWindows(component: String) {
        if (!isWindows) {
            throw UnsupportedPlatformException(
                "$component supports Windows 10/11 only (detected: $osName / $osArch).",
            )
        }
    }

    fun requireWindowsOrNull(): String? =
        if (isWindows) null else "$osName is not supported. Lumen Launcher requires Windows 10 or 11."

    /** Mojang's `os.name` token for rule evaluation: `windows`, `osx`, `linux`. */
    val mojangOsName: String
        get() = when (family) {
            Family.WINDOWS -> "windows"
            Family.MACOS -> "osx"
            Family.LINUX -> "linux"
            Family.UNKNOWN -> "unknown"
        }

    /** Mojang's `os.arch` token: `x86`, `x86_64`, `arm64`. */
    val mojangArch: String
        get() = when (osArch.lowercase()) {
            "amd64", "x86_64", "x64" -> "x86_64"
            "x86", "i386", "i686" -> "x86"
            "aarch64", "arm64" -> "arm64"
            else -> osArch.lowercase()
        }

    /** Windows 10+ check via the version string (`10.0.` prefix means Windows 10/11). */
    val isWindows10OrNewer: Boolean by lazy {
        if (!isWindows) return@lazy false
        (System.getProperty("os.version") ?: "").startsWith("10.") ||
            (System.getProperty("os.version") ?: "").startsWith("11.")
    }
}

class UnsupportedPlatformException(message: String) : RuntimeException(message)