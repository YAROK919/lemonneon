package com.lumen.launcher.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp

/**
 * The type scale.
 *
 * Sizes are getters built from a cached [TypeSet]; scaling the whole UI is therefore a matter of
 * multiplying the source sizes, never of overriding a style at a call site. The cache matters:
 * a fresh `TextStyle` per access would fail Compose's equality check in `Text` every frame and
 * recompose the entire screen for nothing. The cache is keyed on palette identity *and* the
 * scale, so it rebuilds exactly when a colour or a size actually changed.
 *
 * Letter spacing is expressed in `em`, so it follows the scaled font size on its own.
 */
object LumenType {

    private val display = FontFamily.SansSerif
    private val monoFamily = FontFamily.Monospace

    val SplashTitle: TextStyle get() = cache().splashTitle
    val ScreenTitle: TextStyle get() = cache().screenTitle
    val SectionTitle: TextStyle get() = cache().sectionTitle
    val Crumb: TextStyle get() = cache().crumb
    val BodyText: TextStyle get() = cache().bodyText
    val BodyStrong: TextStyle get() = cache().bodyStrong
    val Caption: TextStyle get() = cache().caption
    val PillText: TextStyle get() = cache().pillText
    val Button: TextStyle get() = cache().button
    val Code: TextStyle get() = cache().code
    val Path: TextStyle get() = cache().path

    /** Material wrapper, rebuilt with the same cache so text inside Material components scales too. */
    val material: Typography get() = cache().material

    private class TypeSet(
        val splashTitle: TextStyle,
        val screenTitle: TextStyle,
        val sectionTitle: TextStyle,
        val crumb: TextStyle,
        val bodyText: TextStyle,
        val bodyStrong: TextStyle,
        val caption: TextStyle,
        val pillText: TextStyle,
        val button: TextStyle,
        val code: TextStyle,
        val path: TextStyle,
        val material: Typography,
    )

    private var cached: TypeSet? = null
    private var cachedPalette: ThemePalette? = null
    private var cachedScale: Float = -1f

    private fun cache(): TypeSet {
        val palette = ThemeRuntime.palette
        val scale = ThemeRuntime.fontScale
        val existing = cached
        if (existing != null && cachedPalette === palette && cachedScale == scale) return existing
        val built = build(palette, scale)
        cached = built
        cachedPalette = palette
        cachedScale = scale
        return built
    }

    private fun build(p: ThemePalette, scale: Float): TypeSet {
        fun TextUnit.s(): TextUnit = if (isSpecified) this * scale else this

        val splashTitle = TextStyle(
            fontFamily = display,
            fontWeight = FontWeight.Bold,
            fontSize = 34.sp.s(),
            letterSpacing = (-0.04f).em,
            color = p.text,
        )
        val screenTitle = TextStyle(
            fontFamily = display,
            fontWeight = FontWeight.Bold,
            fontSize = 26.sp.s(),
            letterSpacing = (-0.03f).em,
            color = p.text,
        )
        val sectionTitle = TextStyle(
            fontFamily = display,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp.s(),
            letterSpacing = (-0.01f).em,
            color = p.text,
        )
        val crumb = TextStyle(
            fontFamily = display,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp.s(),
            letterSpacing = 0.14f.em,
            color = p.textMuted2,
        )
        val bodyText = TextStyle(
            fontFamily = display,
            fontWeight = FontWeight.Normal,
            fontSize = 13.sp.s(),
            lineHeight = 20.sp.s(),
            color = p.textMuted,
        )
        val bodyStrong = TextStyle(
            fontFamily = display,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp.s(),
            color = p.text,
        )
        val caption = TextStyle(
            fontFamily = display,
            fontWeight = FontWeight.Normal,
            fontSize = 11.5.sp.s(),
            lineHeight = 17.sp.s(),
            color = p.textMuted2,
        )
        val pillText = TextStyle(
            fontFamily = display,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp.s(),
            letterSpacing = 0.02f.em,
        )
        val button = TextStyle(
            fontFamily = display,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.5.sp.s(),
        )
        val code = TextStyle(
            fontFamily = monoFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 22.sp.s(),
            letterSpacing = 0.12f.em,
            color = p.accent,
        )
        val path = TextStyle(
            fontFamily = monoFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 11.5.sp.s(),
            color = p.textMuted,
        )

        val material = Typography(
            displayLarge = splashTitle,
            headlineLarge = splashTitle,
            headlineMedium = screenTitle,
            titleLarge = screenTitle,
            titleMedium = sectionTitle,
            bodyLarge = bodyText,
            bodyMedium = bodyText,
            bodySmall = caption,
            labelLarge = button,
            labelMedium = pillText,
            labelSmall = caption,
        )

        return TypeSet(
            splashTitle = splashTitle,
            screenTitle = screenTitle,
            sectionTitle = sectionTitle,
            crumb = crumb,
            bodyText = bodyText,
            bodyStrong = bodyStrong,
            caption = caption,
            pillText = pillText,
            button = button,
            code = code,
            path = path,
            material = material,
        )
    }
}
