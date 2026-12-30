package com.lumen.launcher.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.Files2
import java.nio.file.Files
import java.nio.file.Path

/**
 * Serialisable description of everything Appearance can change.
 *
 * The UI edits this structure and nothing else: [ThemeRuntime] turns it into the palette the
 * composables read, and [ThemeStore] writes it to disk. Keeping one plain data class in the
 * middle is what makes export/import a two-line operation instead of a bespoke format.
 */
@Serializable
data class ThemeConfig(
    /** One of [ThemePresets] ids; `custom` never appears — presets are always a starting point. */
    val preset: String = ThemePresets.LUMEN_ID,
    /** ARGB override of the accent family, or null to keep the preset's own accent. */
    val accentArgb: Long? = null,
    val background: BackgroundMode = BackgroundMode.CHRISTMAS_TREE,
    val color1Argb: Long = 0xFF0F1218,
    val color2Argb: Long = 0xFF0B0D11,
    val imagePath: String? = null,
    val imageBlur: Float = 0f,
    val imageDarken: Float = 0.45f,
    val imageScale: BackgroundScale = BackgroundScale.FILL,
    /** Vertical focal point of the wallpaper crop, 0 = top, 1 = bottom. */
    val imagePosition: Float = 0.5f,
    /** Multiplier applied to every type size; the styles themselves are never redefined. */
    val fontScale: Float = 1f,
    /** Multiplier applied to every corner radius. */
    val cornerScale: Float = 1f,
    val snowEnabled: Boolean = true,
    val snowCapsEnabled: Boolean = true,
    val santaHatEnabled: Boolean = true,
    val snowDensity: SnowDensity = SnowDensity.NORMAL,
) {

    fun normalized(): ThemeConfig = copy(
        accentArgb = accentArgb?.and(0xFFFFFFFFL),
        imageBlur = imageBlur.coerceIn(0f, 48f),
        imageDarken = imageDarken.coerceIn(0f, 0.85f),
        imagePosition = imagePosition.coerceIn(0f, 1f),
        fontScale = fontScale.coerceIn(0.90f, 1.15f),
        cornerScale = cornerScale.coerceIn(0.6f, 1.4f),
    )
}

@Serializable
enum class BackgroundMode(val titleKey: String) {
    /** Animated winter night gradient with aurora and a festive tree — the default backdrop. */
    CHRISTMAS_TREE("theme.backgroundChristmasTree"),
    /** The launcher's own vertical gradient. */
    GRADIENT("theme.backgroundGradient"),
    SOLID("theme.backgroundSolid"),
    TWO_COLOR("theme.backgroundCustom"),
    IMAGE("theme.backgroundImage"),
}

@Serializable
enum class BackgroundScale(val titleKey: String) {
    FILL("theme.scaleFill"),
    FIT("theme.scaleFit"),
}

@Serializable
enum class SnowDensity(val titleKey: String, val particles: Int) {
    CALM("theme.snowCalm", 30),
    NORMAL("theme.snowNormal", 65),
    BLIZZARD("theme.snowBlizzard", 120),
}

/**
 * The concrete colours every composable reads.
 *
 * This is a value snapshot, not a theme object with behaviour: [ThemePresets] builds one per
 * preset, [withAccent] rebuilds the accent family, and [ThemeRuntime] publishes whichever is
 * current. That keeps [LumenColors] a set of getters with no logic of their own.
 */
data class ThemePalette(
    val id: String,
    val title: String,
    val dark: Boolean,
    val bg: Color,
    val bg2: Color,
    val panel: Color,
    val panel2: Color,
    val text: Color,
    val textMuted: Color,
    val textMuted2: Color,
    val accent: Color,
    val accentDim: Color,
    val accentBright: Color,
    val accentDeep: Color,
    val onAccent: Color,
    val lavender: Color,
    val amber: Color,
    val rose: Color,
) {
    /** Hairlines and translucent fills follow the scheme: white ink on dark, black on light. */
    val stroke: Color get() = if (dark) Color(0x12FFFFFF) else Color(0x14000000)
    val stroke2: Color get() = if (dark) Color(0x1FFFFFFF) else Color(0x21000000)
    val fillLow: Color get() = if (dark) Color(0x0BFFFFFF) else Color(0x0D000000)
    val fillMid: Color get() = if (dark) Color(0x14FFFFFF) else Color(0x14000000)
    val fillHigh: Color get() = if (dark) Color(0x17FFFFFF) else Color(0x17000000)
    val monoBackground: Color get() = if (dark) Color(0x47000000) else Color(0x0F000000)
    val track: Color get() = if (dark) Color(0x12FFFFFF) else Color(0x14000000)
    val accentGlow: Color get() = accent.copy(alpha = 0.16f)
    val lavenderGlow: Color get() = lavender.copy(alpha = 0.23f)

    /**
     * Rebuild the accent family for a user-picked colour.
     *
     * Bright/deep are the two stops of the primary button gradient; dim is the muted border
     * tone. On-accent text flips to black on light accents instead of always white, which is
     * the only way a yellow accent keeps its label readable.
     */
    fun withAccent(argb: Long): ThemePalette {
        val base = Color(argb)
        val bright = base.blendWith(Color.White, 0.14f)
        val deep = base.blendWith(Color.Black, 0.14f)
        val onAccent = if (base.luminance() > 0.32f) Color(0xFF0A0D12) else Color.White
        return copy(
            id = "custom",
            title = "$title · custom accent",
            accent = base,
            accentBright = bright,
            accentDeep = deep,
            accentDim = base.blendWith(bg, 0.55f),
            onAccent = onAccent,
        )
    }
}

private fun Color.blendWith(other: Color, amount: Float): Color {
    val t = amount.coerceIn(0f, 1f)
    return Color(
        red = red + (other.red - red) * t,
        green = green + (other.green - green) * t,
        blue = blue + (other.blue - blue) * t,
        alpha = 1f,
    )
}

/** The five shipped presets. Lumen is first because it is what every existing build looks like. */
object ThemePresets {

    const val LUMEN_ID = "lumen"

    val lumen = ThemePalette(
        id = LUMEN_ID,
        title = "theme.presetLumen",
        dark = true,
        bg = Color(0xFF0B0D11),
        bg2 = Color(0xFF0F1218),
        panel = Color(0xFF141821),
        panel2 = Color(0xFF191E29),
        text = Color(0xFFE8EBF2),
        textMuted = Color(0xFF8B93A7),
        textMuted2 = Color(0xFF808898),
        accent = Color(0xFF7DF0C4),
        accentDim = Color(0xFF2F6B58),
        accentBright = Color(0xFF8EF7CF),
        accentDeep = Color(0xFF5FD9AC),
        onAccent = Color(0xFF06231A),
        lavender = Color(0xFFA9A2FF),
        amber = Color(0xFFFFCF7A),
        rose = Color(0xFFFF8F9C),
    )

    val midnight = ThemePalette(
        id = "midnight",
        title = "theme.presetMidnight",
        dark = true,
        bg = Color(0xFF060810),
        bg2 = Color(0xFF0A0E18),
        panel = Color(0xFF0F1524),
        panel2 = Color(0xFF131A2C),
        text = Color(0xFFE6EAF6),
        textMuted = Color(0xFF8C96B2),
        textMuted2 = Color(0xFF8590AC),
        accent = Color(0xFF7DA2FF),
        accentDim = Color(0xFF2C3F6B),
        accentBright = Color(0xFF9BB8FF),
        accentDeep = Color(0xFF5E86E8),
        onAccent = Color(0xFF061230),
        lavender = Color(0xFFB7A4FF),
        amber = Color(0xFFFFD08A),
        rose = Color(0xFFFF8FA3),
    )

    val neon = ThemePalette(
        id = "neon",
        title = "theme.presetNeon",
        dark = true,
        bg = Color(0xFF0A0710),
        bg2 = Color(0xFF0E0A18),
        panel = Color(0xFF151024),
        panel2 = Color(0xFF1B1430),
        text = Color(0xFFF2E9FF),
        textMuted = Color(0xFFA796BE),
        textMuted2 = Color(0xFF9C8CB4),
        accent = Color(0xFFFF5FD2),
        accentDim = Color(0xFF6B2F5C),
        accentBright = Color(0xFFFF8FE0),
        accentDeep = Color(0xFFDD3FAF),
        onAccent = Color(0xFF2B0620),
        lavender = Color(0xFF8FE8FF),
        amber = Color(0xFFFFE066),
        rose = Color(0xFFFF7B8A),
    )

    val forest = ThemePalette(
        id = "forest",
        title = "theme.presetForest",
        dark = true,
        bg = Color(0xFF0A100C),
        bg2 = Color(0xFF0E1710),
        panel = Color(0xFF121D15),
        panel2 = Color(0xFF17251B),
        text = Color(0xFFE7F0E6),
        textMuted = Color(0xFF93A894),
        textMuted2 = Color(0xFF8BA08C),
        accent = Color(0xFF9BE07A),
        accentDim = Color(0xFF3B5E33),
        accentBright = Color(0xFFB6EE9A),
        accentDeep = Color(0xFF78C25A),
        onAccent = Color(0xFF0B1F08),
        lavender = Color(0xFFC6B7FF),
        amber = Color(0xFFE8CF7A),
        rose = Color(0xFFE58F96),
    )

    /**
     * The light preset.
     *
     * Colours are chosen against the surfaces they actually sit on (white panels on a
     * #EDF0F5 background). Accent used as text is #0C6E4F (≈5.6:1 on white); the button
     * gradient darkens to #0F7A57 → #0A5F45 so white labels keep ≥4.5:1, which the shipped
     * mint (#7DF0C4) could not do on a light background.
     */
    val light = ThemePalette(
        id = "light",
        title = "theme.presetLight",
        dark = false,
        bg = Color(0xFFEDF0F5),
        bg2 = Color(0xFFF6F8FB),
        panel = Color(0xFFFFFFFF),
        panel2 = Color(0xFFF7F9FC),
        text = Color(0xFF1A1F29),
        textMuted = Color(0xFF4C5667),
        textMuted2 = Color(0xFF59647A),
        accent = Color(0xFF0C6E4F),
        accentDim = Color(0xFF9CCBB9),
        accentBright = Color(0xFF0F7A57),
        accentDeep = Color(0xFF0A5F45),
        onAccent = Color(0xFFFFFFFF),
        lavender = Color(0xFF5B4BC4),
        amber = Color(0xFF8A5A00),
        rose = Color(0xFFB3263F),
    )

    val all: List<ThemePalette> = listOf(lumen, midnight, neon, forest, light)

    fun byId(id: String): ThemePalette = all.firstOrNull { it.id == id } ?: lumen
}

/**
 * The single mutable cell the palette getters read.
 *
 * Why snapshot state instead of a `CompositionLocal`: `LumenColors.Mint` is read from dozens of
 * composables *and* from draw lambdas, `remember` calculations and non-composable helpers. A
 * CompositionLocal would only serve the first group. A snapshot-backed getter subscribes
 * whoever reads it — composition, draw or layout — and needs no call-site migration at all.
 */
object ThemeRuntime {

    var config: ThemeConfig by mutableStateOf(ThemeConfig())
        private set

    var palette: ThemePalette by mutableStateOf(ThemePresets.lumen)
        private set

    var fontScale: Float by mutableStateOf(1f)
        private set

    var cornerScale: Float by mutableStateOf(1f)
        private set

    fun apply(next: ThemeConfig) {
        val normalized = next.normalized()
        val base = ThemePresets.byId(normalized.preset)
        val resolved = normalized.accentArgb?.let { base.withAccent(it) } ?: base
        palette = resolved
        config = normalized
        fontScale = normalized.fontScale
        cornerScale = normalized.cornerScale
    }
}

/** Reads/writes the active theme under `%APPDATA%\Lumen\theme.json`. */
object ThemeStore {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
        prettyPrint = true
    }

    val file: Path get() = AppPaths.root.resolve("theme.json")

    fun load(): ThemeConfig {
        if (!Files.exists(file)) return ThemeConfig()
        // A corrupt theme must surface as a banner, not as a silent reset indistinguishable
        // from a user who never opened the editor.
        return json.decodeFromString(ThemeConfig.serializer(), Files.readString(file)).normalized()
    }

    fun save(config: ThemeConfig) {
        val text = json.encodeToString(ThemeConfig.serializer(), config.normalized())
        writeAtomically(file, text)
    }

    fun export(config: ThemeConfig, target: Path) {
        val text = json.encodeToString(ThemeConfig.serializer(), config.normalized())
        writeAtomically(target, text)
    }

    fun import(source: Path): ThemeConfig {
        val text = Files.readString(source)
        return json.decodeFromString(ThemeConfig.serializer(), text).normalized()
    }

    /** `*.part` + atomic move, per the project's write contract. */
    private fun writeAtomically(target: Path, text: String) {
        Files2.ensureParent(target)
        val part = Files2.partFile(target)
        Files.writeString(part, text)
        Files2.atomicMove(part, target)
    }
}

/** `Color` → ARGB `Long`, the form [ThemeConfig] stores. */
fun Color.toArgbLong(): Long = toArgb().toLong() and 0xFFFFFFFFL
