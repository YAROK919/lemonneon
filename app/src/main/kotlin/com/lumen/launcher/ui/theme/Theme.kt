package com.lumen.launcher.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp

/**
 * Spacing and radii.
 *
 * Radii are getters scaled by [ThemeRuntime.cornerScale]; paddings and sizes are not, because
 * "larger corners" must not quietly shrink the layout. The multiplier is applied here, at
 * the token, rather than at every `RoundedCornerShape(...)` call site.
 */
object LumenDimens {

    private val scale: Float get() = ThemeRuntime.cornerScale

    val CardRadius: Dp get() = (20 * scale).dp
    val PanelRadius: Dp get() = (18 * scale).dp
    val ButtonRadius: Dp get() = (14 * scale).dp
    val ChipRadius: Dp get() = (12 * scale).dp
    val InputRadius: Dp get() = (12 * scale).dp
    val StatRadius: Dp get() = (13 * scale).dp

    /** Pills stay fully round at any multiplier — scaling them past half their height is a bug. */
    val PillRadius: Dp get() = 999.dp

    val RailWidth = 78.dp
    val RailButtonSize = 52.dp
    val RailIconBox = 21.dp
    val RailButtonGap = 6.dp
    val RailIndicatorHeight = 24.dp
    val RailIndicatorWidth = 3.dp

    val ScreenPadding = 28.dp
    val ScreenPaddingVertical = 22.dp
    val SectionGap = 18.dp
    val FocusRingWidth = 2.dp

    val Icon = 16.dp
    val IconLarge = 20.dp

    // Shapes were values too; they now follow the radius tokens, so a corner-scale change
    // reaches every card that uses these instead of the caller's own RoundedCornerShape.
    val CardShape get() = RoundedCornerShape(CardRadius)
    val PanelShape get() = RoundedCornerShape(PanelRadius)
    val ButtonShape get() = RoundedCornerShape(ButtonRadius)
    val ChipShape get() = RoundedCornerShape(ChipRadius)
    val PillShape get() = RoundedCornerShape(PillRadius)
    val InputShape get() = RoundedCornerShape(InputRadius)
}

/** Kept for the high-contrast experiments already wired into the diagnostics screen. */
object LumenContrast {
    @Volatile
    var highContrast: Boolean = false
}

/**
 * Material wrapper.
 *
 * The scheme is rebuilt from the current [ThemeRuntime.palette] (remembered per palette identity
 * so a recomposition does not build a new ColorScheme every frame). `darkColorScheme` vs
 * `lightColorScheme` matters as much as the colours: Material derives its own `surfaceContainer*`
 * and ripple tints from the scheme's brightness, and picking the wrong one makes a light theme
 * read as a grey dark theme.
 */
@Composable
fun LumenTheme(content: @Composable () -> Unit) {
    val palette = ThemeRuntime.palette
    val scheme = remember(palette) {
        val base = if (palette.dark) darkColorScheme() else lightColorScheme()
        base.copy(
            primary = palette.accentBright,
            onPrimary = palette.onAccent,
            primaryContainer = palette.accentDeep,
            onPrimaryContainer = palette.onAccent,
            secondary = palette.lavender,
            onSecondary = if (palette.dark) palette.onAccent else Color.White,
            tertiary = palette.amber,
            onTertiary = if (palette.dark) Color(0xFF1A1200) else Color.White,
            error = palette.rose,
            onError = if (palette.dark) Color.Black else Color.White,
            background = palette.bg,
            onBackground = palette.text,
            surface = palette.panel,
            onSurface = palette.text,
            surfaceVariant = palette.panel2,
            onSurfaceVariant = palette.textMuted,
            outline = palette.stroke2,
            outlineVariant = palette.stroke,
        )
    }
    MaterialTheme(colorScheme = scheme, typography = LumenType.material, content = content)
}
