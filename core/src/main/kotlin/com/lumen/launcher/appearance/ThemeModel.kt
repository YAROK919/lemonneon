package com.lumen.launcher.appearance

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ThemeSpec(
    val schema: Int = THEME_SCHEMA,
    val id: String,                       // [a-z0-9-]{1,40}
    val name: String,                     // 1..60 символов
    val author: String = "",
    val builtIn: Boolean = false,
    val colors: ThemeColors = ThemeColors(),
    val accent: AccentSpec = AccentSpec(),
    val background: BackgroundSpec = BackgroundSpec.Gradient(
        top = "#FFFFFF", bottom = "#000000", // Default values for safety
    ),
    val updatedAt: Long = 0L,
) {
    companion object { const val THEME_SCHEMA = 1 }
}

@Serializable
data class ThemeColors(
    val bg: String = "#0B0D11",
    val bg2: String = "#0F1218",
    val panel: String = "#141821",
    val panel2: String = "#191E29",
    val text: String = "#E8EBF2",
    val textMuted: String = "#8B93A7",
    val textMuted2: String = "#808898",
    val stroke: String = "#12FFFFFF",
    val stroke2: String = "#1FFFFFFF",
    val lavender: String = "#A9A2FF",
    val amber: String = "#FFCF7A",
    val rose: String = "#FF8F9C",
)

@Serializable
data class AccentSpec(
    val base: String = "#7DF0C4",
    val bright: String? = null,
    val deep: String? = null,
    val onAccent: String? = null,
    val dim: String? = null,
)

@Serializable
sealed interface BackgroundSpec {
    @Serializable @SerialName("solid")
    data class Solid(val color: String) : BackgroundSpec

    @Serializable @SerialName("gradient")
    data class Gradient(
        val top: String,
        val bottom: String,
        val pivot: Float = 0.4f,
    ) : BackgroundSpec

    @Serializable @SerialName("image")
    data class Image(
        val file: String,
        val dim: Float = 0.45f,
        val blurPx: Int = 24,
        val fit: ImageFit = ImageFit.Cover,
    ) : BackgroundSpec
}

@Serializable
enum class ImageFit { @SerialName("cover") Cover, @SerialName("contain") Contain }
