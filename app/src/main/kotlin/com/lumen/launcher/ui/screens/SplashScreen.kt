package com.lumen.launcher.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.unit.dp
import com.lumen.launcher.Version
import com.lumen.launcher.ui.components.LumenIndeterminateBar
import com.lumen.launcher.ui.components.LumenProgressBar
import com.lumen.launcher.ui.i18n.Localization
import com.lumen.launcher.ui.theme.LumenColors
import com.lumen.launcher.ui.theme.LumenDimens
import com.lumen.launcher.ui.theme.LumenType

/**
 * The splash: brand mark, wordmark, a 340 dp progress bar and the live "what is happening"
 * line. It is the only screen with a centred composition — everywhere else the content is
 * left-aligned, which is what makes the splash feel like a moment rather than a page.
 *
 * [progress] is `null` while the launcher is starting (indeterminate) and a value while files
 * are being verified or downloaded.
 */
@Composable
fun SplashScreen(
    progress: Float?,
    caption: String,
    hint: String,
    modifier: Modifier = Modifier,
) {
    val markScale = remember { Animatable(0.92f) }
    LaunchedEffect(Unit) { markScale.animateTo(1f, tween(420)) }

    Box(
        modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(LumenColors.MintGlow.copy(alpha = 0.08f), Color.Transparent),
                    center = Offset(0.5f, 0.38f),
                    radius = 900f,
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .size(96.dp)
                    .background(
                        Brush.linearGradient(listOf(LumenColors.MintBright, LumenColors.MintDeep)),
                        RoundedCornerShape(30.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(38.dp)
                        .drawBehind {
                            val spark = Path().apply {
                                moveTo(size.width / 2f, 0f)
                                cubicTo(size.width, size.height * 0.32f, size.width, size.height * 0.68f, size.width / 2f, size.height)
                                cubicTo(0f, size.height * 0.68f, 0f, size.height * 0.32f, size.width / 2f, 0f)
                                close()
                            }
                            drawPath(spark, LumenColors.OnMint)
                        },
                )
            }

            Spacer(Modifier.height(26.dp))

            Text(
                text = buildAnnotatedString {
                    append("Lumen")
                    withStyle(SpanStyle(color = LumenColors.Mint)) { append(".") }
                },
                style = LumenType.SplashTitle,
                color = LumenColors.Text,
            )

            Spacer(Modifier.height(10.dp))

            Text(
                text = Localization.strings.tagline,
                style = LumenType.BodyText,
                color = LumenColors.TextMuted,
            )

            Spacer(Modifier.height(54.dp))

            Box(Modifier.width(340.dp)) {
                if (progress != null) {
                    LumenProgressBar(progress)
                } else {
                    LumenIndeterminateBar()
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(
                Modifier.width(340.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = caption,
                    style = LumenType.Path,
                    color = LumenColors.TextMuted,
                    maxLines = 1,
                )
                if (progress != null) {
                    Text(
                        text = "${(progress * 100).toInt()}%",
                        style = LumenType.Path.copy(color = LumenColors.Mint),
                    )
                }
            }

            Spacer(Modifier.height(26.dp))

            Text(
                text = hint,
                style = LumenType.Caption,
                color = LumenColors.TextMuted2,
                modifier = Modifier.width(340.dp),
            )
        }

        Text(
            text = "${Version.displayName} · Windows 10/11",
            style = LumenType.Caption,
            color = LumenColors.TextMuted2,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = LumenDimens.ScreenPadding),
        )
    }
}