package com.lumen.launcher.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lumen.launcher.screenshots.ScreenshotEntry
import com.lumen.launcher.ui.AppState
import com.lumen.launcher.ui.i18n.Localization
import com.lumen.launcher.ui.theme.LumenColors
import com.lumen.launcher.ui.theme.LumenType

/** Full screenshots gallery card used on the Diagnostics screen. */
@Composable
fun ScreenshotsCard(state: AppState, modifier: Modifier = Modifier) {
    LaunchedEffect(state.selectedInstanceId) { state.refreshScreenshots() }
    LumenCard(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(22.dp)) {
            ScreenshotsHeader(state)
            Spacer(Modifier.height(12.dp))
            ScreenshotsGridBody(state, maxRows = 2)
        }
    }
}

/** Compact collapsible screenshots strip shown inside the Library Installed tab. */
@Composable
fun ScreenshotsCollapsibleBar(state: AppState, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(state.selectedInstanceId) { state.refreshScreenshots() }
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(LumenColors.Panel.copy(alpha = 0.68f))
            .border(1.dp, LumenColors.Stroke, RoundedCornerShape(13.dp)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = Localization.tr("screenshots.title"),
                style = LumenType.BodyStrong,
                color = LumenColors.Text,
            )
            LumenPill(
                text = state.screenshots.size.toString(),
                tone = if (state.screenshots.isEmpty()) PillTone.Neutral else PillTone.Mint,
            )
            Spacer(Modifier.weight(1f))
            LumenButton(
                text = Localization.tr("screenshots.openFolder"),
                onClick = state::openScreenshotsFolder,
                primary = false,
                height = 30.dp,
                textStyle = LumenType.Caption,
            )
            Text(
                text = if (expanded) "\u25B4" else "\u25BE",
                style = LumenType.BodyStrong,
                color = LumenColors.TextMuted,
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp)) {
                ScreenshotsGridBody(state, maxRows = 2)
            }
        }
    }
}

@Composable
private fun ScreenshotsHeader(state: AppState) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = Localization.tr("screenshots.title"),
            style = LumenType.SectionTitle,
            color = LumenColors.Text,
        )
        LumenPill(
            text = state.screenshots.size.toString(),
            tone = if (state.screenshots.isEmpty()) PillTone.Neutral else PillTone.Mint,
        )
        Spacer(Modifier.weight(1f))
        LumenButton(
            text = Localization.tr("screenshots.refresh"),
            onClick = state::refreshScreenshots,
            primary = false,
            height = 32.dp,
            textStyle = LumenType.Caption,
        )
        LumenButton(
            text = Localization.tr("screenshots.openFolder"),
            onClick = state::openScreenshotsFolder,
            primary = false,
            height = 32.dp,
            textStyle = LumenType.Caption,
            snowCap = true,
        )
    }
}

@Composable
private fun ScreenshotsGridBody(state: AppState, maxRows: Int) {
    val entries = state.screenshots
    when {
        state.screenshotsLoading && entries.isEmpty() -> {
            LumenIndeterminateBar(Modifier.fillMaxWidth())
        }
        entries.isEmpty() -> {
            Text(
                text = Localization.tr("screenshots.empty"),
                style = LumenType.Caption,
                color = LumenColors.TextMuted2,
            )
        }
        else -> {
            val capped = entries.take(maxRows * 4)
            val rows = ((capped.size + 2) / 3).coerceIn(1, maxRows)
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 210.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height((rows * 204).dp),
            ) {
                items(capped, key = { it.cacheKey }) { entry ->
                    ScreenshotTile(state = state, entry = entry)
                }
            }
        }
    }
}

@Composable
private fun ScreenshotTile(state: AppState, entry: ScreenshotEntry) {
    var thumbnail by remember(entry.cacheKey) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(entry.cacheKey) {
        thumbnail = state.loadScreenshotThumbnail(entry)
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(LumenColors.FillLow)
            .border(1.dp, LumenColors.Stroke, RoundedCornerShape(12.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(LumenColors.MonoBackground)
                .clickable { state.openScreenshot(entry) },
            contentAlignment = Alignment.Center,
        ) {
            val bmp = thumbnail
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = entry.fileName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = Localization.tr("screenshots.loadingThumb"),
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted2,
                )
            }
        }
        Text(
            text = entry.fileName,
            style = LumenType.Caption,
            color = LumenColors.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = formatScreenshotSize(entry.sizeBytes),
                style = LumenType.Caption,
                color = LumenColors.TextMuted2,
                modifier = Modifier.weight(1f),
            )
            LumenButton(
                text = Localization.tr("screenshots.open"),
                onClick = { state.openScreenshot(entry) },
                primary = false,
                height = 28.dp,
                textStyle = LumenType.Caption,
            )
            LumenButton(
                text = Localization.tr("screenshots.copyShort"),
                onClick = { state.copyScreenshotToClipboard(entry) },
                primary = false,
                height = 28.dp,
                textStyle = LumenType.Caption,
            )
        }
    }
}

private fun formatScreenshotSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}
