package com.lumen.launcher.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * The palette every composable reads.
 *
 * These used to be `const`-like values, which is exactly why the theme editor could not exist:
 * a `val Mint = Color(...)` is baked into the call site's artifact the first time a composable
 * runs. They are getters now, each one a snapshot read of [ThemeRuntime.palette], so changing the
 * theme invalidates composition, layout and draw without a single call site being touched.
 *
 * Names stay as they were (`Mint` still means «the accent»), because hundreds of call sites say
 * `LumenColors.Mint` and renaming them would have been the rewrite the plan ruled out.
 */
object LumenColors {

    private val p: ThemePalette get() = ThemeRuntime.palette

    val Bg: Color get() = p.bg
    val Bg2: Color get() = p.bg2
    val Panel: Color get() = p.panel
    val Panel2: Color get() = p.panel2

    val Stroke: Color get() = p.stroke
    val Stroke2: Color get() = p.stroke2

    val Text: Color get() = p.text
    val TextMuted: Color get() = p.textMuted
    val TextMuted2: Color get() = p.textMuted2

    /** The accent family. `Mint` is the name kept for compatibility; it *is* the accent. */
    val Mint: Color get() = p.accent
    val MintDim: Color get() = p.accentDim
    val MintBright: Color get() = p.accentBright
    val MintDeep: Color get() = p.accentDeep
    val OnMint: Color get() = p.onAccent

    val Lavender: Color get() = p.lavender
    val Amber: Color get() = p.amber
    val Rose: Color get() = p.rose

    val FillLow: Color get() = p.fillLow
    val FillMid: Color get() = p.fillMid
    val FillHigh: Color get() = p.fillHigh
    val MonoBackground: Color get() = p.monoBackground

    val MintGlow: Color get() = p.accentGlow
    val LavenderGlow: Color get() = p.lavenderGlow

    val Track: Color get() = p.track
    val ProgressActive: Color get() = p.accent
}
