package com.lumen.launcher.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Theme snapshot handed down from [com.lumen.launcher.ui.Shell].
 *
 * `LumenColors` keeps reading [ThemeRuntime] directly because dozens of draw lambdas and plain
 * helpers need the same values without a Composition scope. The local exists for the shell layers
 * that can take an explicit value: it makes the active config and palette visible at the provider
 * boundary and gives the remaining call sites a gradual migration path.
 */
data class LumenThemeState(
    val config: ThemeConfig,
    val palette: ThemePalette,
)

val LocalLumenTheme = staticCompositionLocalOf<LumenThemeState> {
    error("Lumen theme is only available inside LumenShell")
}
