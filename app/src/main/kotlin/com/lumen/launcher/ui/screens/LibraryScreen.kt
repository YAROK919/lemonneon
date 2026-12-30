package com.lumen.launcher.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lumen.launcher.content.ContentType
import com.lumen.launcher.content.InstalledContent
import com.lumen.launcher.mods.ModProject
import com.lumen.launcher.mods.ModProjectType
import com.lumen.launcher.mods.ModSource
import com.lumen.launcher.ui.AppState
import com.lumen.launcher.ui.OptionalDependencyRequest
import com.lumen.launcher.ui.ShaderLoaderChoice
import com.lumen.launcher.ui.ShaderLoaderPrompt
import com.lumen.launcher.ui.i18n.Localization
import com.lumen.launcher.ui.components.LumenButton
import com.lumen.launcher.ui.components.LumenCard
import com.lumen.launcher.ui.components.LumenChip
import com.lumen.launcher.ui.components.LumenIndeterminateBar
import com.lumen.launcher.ui.components.LumenPill
import com.lumen.launcher.ui.components.LumenProgressBar
import com.lumen.launcher.ui.components.LumenSwitch
import com.lumen.launcher.ui.components.LumenTabs
import com.lumen.launcher.ui.components.PillTone
import com.lumen.launcher.ui.components.RemoteIcon
import com.lumen.launcher.ui.components.ScreenshotsCollapsibleBar
import com.lumen.launcher.ui.components.TactileTextAction
import com.lumen.launcher.ui.components.pressScale
import com.lumen.launcher.ui.components.pressSpec
import com.lumen.launcher.ui.components.reduceMotion
import com.lumen.launcher.ui.components.tactileSpec
import com.lumen.launcher.ui.theme.LumenColors
import com.lumen.launcher.ui.theme.LumenDimens
import com.lumen.launcher.ui.theme.LumenType
import kotlinx.coroutines.delay

/**
 * Library: one screen that covers both faces of the product — the catalogue behind
 * `ModRepository` and the content already inside the selected instance. The "Installed" tab
 * is not a separate screen because the user's mental model is one shelf, not two.
 *
 * All four tabs share one [AppState]: the first three are catalogue queries narrowed by
 * [ModProjectType], the fourth reads the installed-content table. Switching tabs reloads with a
 * skeleton rather than freezing the previous grid, and a tab with nothing in it gets a real empty
 * state with a way out.
 */
@Composable
fun LibraryScreen(state: AppState, modifier: Modifier = Modifier) {
    var searchText by remember { mutableStateOf(state.catalogueQuery) }
    var userSearchSeq by remember { mutableStateOf(0) }
    val searchFocus = remember { FocusRequester() }

    // Keep the visible search box aligned when switching tabs or resetting filters changes state.catalogueQuery.
    LaunchedEffect(state.catalogueQuery) {
        if (searchText != state.catalogueQuery) {
            searchText = state.catalogueQuery
        }
    }

    // First visit loads the default category. Without this the grid is empty until the user
    // presses "Check updates", which reads as a broken screen rather than a slow one.
    LaunchedEffect(Unit) {
        if (state.catalogueResults.isEmpty() && !state.catalogueLoading) {
            state.searchCatalogue()
        }
    }

    // Keystroke debounce: only triggered by actual user edits in SearchField so restoring a
    // tab's saved query and pagination in selectLibraryTab never resets that tab back to page 1.
    LaunchedEffect(userSearchSeq) {
        if (userSearchSeq == 0) return@LaunchedEffect
        delay(200)
        state.searchCatalogue()
    }

    Column(
        modifier
            .fillMaxSize()
            .padding(
                horizontal = LumenDimens.ScreenPadding,
                vertical = LumenDimens.ScreenPaddingVertical,
            ),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(state.strings.library, style = LumenType.Crumb, color = LumenColors.TextMuted2)
                Spacer(Modifier.height(4.dp))
                Text(
                    Localization.format("ui.0188"),
                    style = LumenType.ScreenTitle,
                    color = LumenColors.Text,
                )
            }
            LumenButton(
                text = Localization.tr("extImport.button"),
                onClick = state::openExternalImportDialog,
                primary = false,
                snowCap = true,
            )
            Spacer(Modifier.width(10.dp))
            val sourceButtonLabel = when (state.catalogueSource) {
                ModSource.MODRINTH -> Localization.format("ui.0189")
                ModSource.CURSEFORGE -> Localization.format("ui.0190")
                ModSource.ALL -> Localization.tr("catalog.sourceAll")
            }
            LumenButton(
                text = sourceButtonLabel,
                onClick = state::cycleCatalogueSource,
                primary = false,
                snowCap = true,
            )
        }

        Spacer(Modifier.height(18.dp))

        // segmented tabs + search + context pill
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Tabs(state)
            Box(Modifier.weight(1f)) {
                SearchField(
                    value = searchText,
                    focusRequester = searchFocus,
                    onValueChange = {
                        searchText = it
                        state.catalogueQuery = it
                        userSearchSeq++
                    },
                    onSubmit = { state.searchCatalogue(force = true) },
                    onClear = {
                        searchText = ""
                        state.catalogueQuery = ""
                        state.searchCatalogue(force = true)
                    },
                )
            }
            val instance = state.selectedInstance
            if (state.selectedTab != INSTALLED_TAB && instance != null) {
                val mcVersion = state.activeCatalogueGameVersion.orEmpty()
                val versionFilterLabel = if (state.filterCatalogueByGameVersion && mcVersion.isNotBlank()) {
                    Localization.format("catalog.versionFilterInstance", mcVersion)
                } else {
                    Localization.tr("catalog.versionFilterAll")
                }
                LumenChip(
                    text = versionFilterLabel,
                    selected = state.filterCatalogueByGameVersion,
                    onClick = state::toggleCatalogueGameVersionFilter,
                )
            }
            // The compatibility pill reflects the instance that is actually selected: it opens
            // the selector on click instead of hard-coding a loader nobody chose.
            val pillText = if (instance == null) {
                Localization.format("ui.0191")
            } else {
                buildString {
                    instance.loaderKind?.let { append(it.displayName); append(' ') }
                    append(instance.versionId)
                }
            }
            Box {
                val pillInteraction = remember { MutableInteractionSource() }
                val pillPressed by pillInteraction.collectIsPressedAsState()
                val pillScale by animateFloatAsState(
                    targetValue = if (pillPressed) 0.97f else 1f,
                    animationSpec = pressSpec(),
                    label = "instance-pill-scale",
                )
                Box(
                    Modifier
                        .pressScale(pillScale)
                        .clip(LumenDimens.PillShape)
                        .hoverable(interactionSource = pillInteraction)
                        .clickable(
                            indication = null,
                            interactionSource = pillInteraction,
                            onClick = { state.showInstancePicker = !state.showInstancePicker },
                        ),
                ) {
                    LumenPill(
                        text = pillText,
                        showDot = instance != null,
                        tone = if (instance != null) PillTone.Mint else PillTone.Neutral,
                    )
                }
                if (state.showInstancePicker) {
                    InstancePicker(state)
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        WebInstallBar(state = state, currentQuery = searchText)

        if (state.selectedTab != INSTALLED_TAB && state.catalogueType == ModProjectType.DATAPACK) {
            Spacer(Modifier.height(10.dp))
            DatapackWorldBar(state)
        }

        Spacer(Modifier.height(14.dp))

        // Ctrl+F focuses the search from anywhere in the screen; Esc clears what is typed.
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when {
                        event.key == Key.F && (event.isCtrlPressed || event.isMetaPressed) -> {
                            searchFocus.requestFocus()
                            true
                        }

                        event.key == Key.Escape && searchText.isNotEmpty() -> {
                            searchText = ""
                            state.catalogueQuery = ""
                            state.searchCatalogue(force = true)
                            true
                        }

                        else -> false
                    }
                },
        ) {
            when {
                state.selectedTab == INSTALLED_TAB -> InstalledPane(state)
                state.catalogueLoading && state.catalogueResults.isEmpty() -> LoadingPane(state)
                state.catalogueError != null && state.catalogueResults.isEmpty() ->
                    MessagePane(
                        text = state.catalogueError.orEmpty(),
                        isError = true,
                        retryLabel = state.strings.retry,
                        onRetry = { state.searchCatalogue(force = true) },
                    )

                state.catalogueResults.isEmpty() ->
                    EmptyCatalogue(
                        state = state,
                        filterActive = state.catalogueQuery.isNotBlank(),
                    )

                else -> CatalogueGrid(state)
            }
        }
    }

    // The optional-dependency dialog lives here rather than in AppState: installation starts
    // from this screen, and the choice must be visible where it was made.
    state.optionalRequest?.let { request ->
        OptionalDependenciesDialog(request, state)
    }
    state.shaderLoaderPrompt?.let { prompt ->
        ShaderLoaderPromptDialog(prompt, state)
    }
}

/** Index of the "Installed" tab in the segmented control. */
const val INSTALLED_TAB = 4

/**
 * Optional-dependency picker dialog.
 *
 * Shown before downloading: the user selects what is needed, and installation receives exactly that
 * list. An optional dependency installed silently is an undeclared required
 * dependency, so every checkbox is unchecked by default.
 */
@Composable
private fun ShaderLoaderPromptDialog(prompt: ShaderLoaderPrompt, state: AppState) {
    val recommended = prompt.recommendedLoader
    LumenTitledDialog(
        title = Localization.tr("shaderPrompt.title"),
        onDismiss = { state.resolveShaderLoaderPrompt(ShaderLoaderChoice.CANCEL) },
        width = 560.dp,
        actions = {
            if (recommended != null) {
                LumenButton(
                    text = Localization.format("shaderPrompt.installAuto", recommended.displayName),
                    onClick = { state.resolveShaderLoaderPrompt(ShaderLoaderChoice.INSTALL_LOADER_AND_SHADER) },
                    snowCap = true,
                )
            }
            LumenButton(
                text = Localization.tr("shaderPrompt.shaderOnly"),
                onClick = { state.resolveShaderLoaderPrompt(ShaderLoaderChoice.SHADER_ONLY) },
                primary = recommended == null,
            )
            LumenButton(
                text = state.strings.cancel,
                onClick = { state.resolveShaderLoaderPrompt(ShaderLoaderChoice.CANCEL) },
                primary = false,
            )
        },
    ) {
        val bodyText = if (recommended != null && prompt.loaderKind != null) {
            Localization.format(
                "shaderPrompt.bodyWithLoader",
                prompt.shaderTitle,
                prompt.instanceName,
                prompt.loaderKind.displayName,
                prompt.gameVersion,
                recommended.displayName,
            )
        } else {
            Localization.format(
                "shaderPrompt.bodyNoLoader",
                prompt.shaderTitle,
                prompt.instanceName,
                prompt.gameVersion,
            )
        }
        Text(
            text = bodyText,
            style = LumenType.BodyText,
            color = LumenColors.TextMuted,
        )
    }
}

@Composable
private fun OptionalDependenciesDialog(request: OptionalDependencyRequest, state: AppState) {
    var selected by remember { mutableStateOf(emptySet<String>()) }
    LumenTitledDialog(
        title = Localization.format("ui.0192", request.projectTitle),
        onDismiss = { state.declineOptionalDependencies() },
        actions = {
            LumenButton(
                text = Localization.format("ui.0193"),
                onClick = { state.resolveOptionalDependencies(request.optional.filter { it.id in selected }) },
                enabled = selected.isNotEmpty(),
            )
            Spacer(Modifier.width(10.dp))
            LumenButton(
                text = Localization.format("ui.0194"),
                onClick = { state.declineOptionalDependencies() },
                primary = false,
            )
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                Localization.format("ui.0195", request.projectTitle) +
                    Localization.format("ui.0196"),
                style = LumenType.Caption,
                color = LumenColors.TextMuted2,
            )
            Spacer(Modifier.height(10.dp))
            request.optional.forEach { dependency ->
                val key = dependency.id
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            selected = if (key in selected) selected - key else selected + key
                        }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(16.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(
                                if (key in selected) LumenColors.Mint else Color.Transparent,
                            )
                            .border(
                                width = 1.dp,
                                color = if (key in selected) LumenColors.Mint else LumenColors.Stroke,
                                shape = RoundedCornerShape(5.dp),
                            ),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            dependency.fileName,
                            style = LumenType.BodyText,
                            color = LumenColors.Text,
                        )
                        Text(
                            "${dependency.versionNumber} · ${dependency.source.name.lowercase()}",
                            style = LumenType.Caption,
                            color = LumenColors.TextMuted2,
                        )
                    }
                }
            }
        }
    }
}

/**
 * The instance selector, opened from the compatibility pill.
 *
 * Picking one reloads both faces of the screen: the catalogue (the facets depend on the instance's
 * loader and game version) and the installed list (it is per-instance). Clicking outside closes
 * the popover without changing anything.
 */
@Composable
private fun InstancePicker(state: AppState) {
    Box(Modifier.fillMaxSize()) {
        // Transparent scrim: catches the outside click, stays invisible.
        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = { state.showInstancePicker = false },
                ),
        )
        Column(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = 40.dp)
                .widthIn(min = 260.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(LumenColors.Panel2)
                .border(1.dp, LumenColors.Stroke2, RoundedCornerShape(14.dp))
                .padding(8.dp),
        ) {
            Text(
                Localization.format("ui.0197"),
                style = LumenType.Caption,
                color = LumenColors.TextMuted2,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
            if (state.instances.isEmpty()) {
                Text(
                    Localization.format("ui.0198"),
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted2,
                    modifier = Modifier.padding(8.dp),
                )
            }
            for (instance in state.instances) {
                val selected = state.selectedInstanceId == instance.id
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (selected) LumenColors.MintDim.copy(alpha = 0.35f) else Color.Transparent)
                        .clickable {
                            state.selectInstance(instance.id)
                            state.showInstancePicker = false
                            state.searchCatalogue(force = true)
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(width = 3.dp, height = 18.dp)
                            .background(
                                if (selected) LumenColors.Mint else Color.Transparent,
                                RoundedCornerShape(999.dp),
                            ),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            instance.name,
                            style = LumenType.BodyText,
                            color = if (selected) LumenColors.Text else LumenColors.TextMuted,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                        Text(
                            buildString {
                                instance.loaderKind?.let { append(it.displayName); append(' ') }
                                append(instance.versionId)
                            },
                            style = LumenType.Caption,
                            color = LumenColors.TextMuted2,
                            maxLines = 1,
                        )
                    }
                    Text(
                        Localization.tr("clone.shortButton"),
                        style = LumenType.Caption.copy(color = LumenColors.TextMuted),
                        modifier = Modifier
                            .padding(end = 10.dp)
                            .clickable {
                                state.showInstancePicker = false
                                state.openCloneInstanceDialog(instance.id)
                            },
                    )
                    Text(
                        Localization.format("ui.0199"),
                        style = LumenType.Caption.copy(color = LumenColors.Mint),
                        modifier = Modifier.clickable {
                            state.showInstancePicker = false
                            state.openInstanceEditor(instance.id)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun Tabs(state: AppState) {
    val tabs = listOf(
        Localization.format("ui.0200") to ModProjectType.MOD,
        Localization.format("ui.0201") to ModProjectType.SHADER,
        Localization.format("ui.0202") to ModProjectType.RESOURCEPACK,
        Localization.format("datapack.tab") to ModProjectType.DATAPACK,
        Localization.format("ui.0203") to ModProjectType.MOD,
    )
    LumenTabs(
        labels = tabs.map { it.first },
        selectedIndex = state.selectedTab,
        onSelect = { index ->
            val (_, type) = tabs[index]
            val installed = index == INSTALLED_TAB
            state.selectLibraryTab(index = index, type = type, isInstalledTab = installed)
        },
    )
}

@Composable
private fun DatapackWorldBar(state: AppState) {
    LaunchedEffect(state.selectedInstance?.id) {
        state.refreshDatapackWorlds()
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(LumenColors.Panel.copy(alpha = 0.65f))
            .border(1.dp, LumenColors.Stroke, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            Localization.format("datapack.worldLabel"),
            style = LumenType.Caption,
            color = LumenColors.TextMuted,
        )
        if (state.datapackWorlds.isEmpty()) {
            Text(
                Localization.format("datapack.noWorlds"),
                style = LumenType.Caption,
                color = LumenColors.TextMuted2,
            )
        } else {
            for (world in state.datapackWorlds) {
                val active = state.datapackWorldName == world
                val interaction = remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                val scale by animateFloatAsState(
                    targetValue = if (pressed) 0.97f else 1f,
                    animationSpec = pressSpec(),
                    label = "world-pill-scale",
                )
                Box(
                    Modifier
                        .pressScale(scale)
                        .hoverable(interactionSource = interaction)
                        .clickable(
                            indication = null,
                            interactionSource = interaction,
                            onClick = { state.datapackWorldName = world },
                        ),
                ) {
                    LumenPill(
                        text = world,
                        tone = if (active) PillTone.Mint else PillTone.Neutral,
                        showDot = active,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchField(
    value: String,
    focusRequester: FocusRequester,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onClear: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(LumenColors.MonoBackground)
            .border(
                if (focused) 2.dp else 1.dp,
                if (focused) LumenColors.Mint else LumenColors.Stroke,
                RoundedCornerShape(12.dp),
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SearchGlyph()
        Spacer(Modifier.width(9.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text("Sodium, Iris, Complementary…", style = LumenType.BodyText, color = LumenColors.TextMuted2)
            }
            androidx.compose.foundation.text.BasicTextField(
                value = value,
                onValueChange = onValueChange,
                textStyle = LumenType.BodyText.copy(color = LumenColors.Text),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(LumenColors.Mint),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onFocusChanged { focused = it.isFocused }
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown &&
                            (event.key == Key.Enter || event.key == Key.NumPadEnter)
                        ) {
                            onSubmit()
                            true
                        } else {
                            false
                        }
                    },
            )
        }
        if (value.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            TactileTextAction(
                text = Localization.format("ui.0204"),
                style = LumenType.Caption,
                color = LumenColors.Mint,
                hoverColor = LumenColors.MintBright,
                onClick = onClear,
            )
        }
    }
}

@Composable
private fun SearchGlyph() {
    Box(
        Modifier
            .size(14.dp)
            .drawBehind {
                val w = 1.7.dp.toPx()
                drawCircle(
                    color = LumenColors.TextMuted2,
                    radius = size.minDimension * 0.34f,
                    center = Offset(size.width * 0.42f, size.height * 0.42f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = w),
                )
                drawLine(
                    LumenColors.TextMuted2,
                    Offset(size.width * 0.68f, size.height * 0.68f),
                    Offset(size.width * 0.93f, size.height * 0.95f),
                    strokeWidth = w,
                    cap = StrokeCap.Round,
                )
            },
    )
}

@Composable
private fun CatalogueGrid(state: AppState) {
    // Focus the first card when the grid is (re)entered: the ticket asks for focus to move there
    // on a tab switch, and Compose has no way to reach into a lazy list without a requester, so
    // the first card owns one for as long as the list identity stays the same.
    val firstCardFocus = remember(state.selectedTab, state.catalogueSource) { FocusRequester() }
    val gridState = rememberLazyGridState()
    LaunchedEffect(state.catalogueResults.size, state.selectedTab, state.catalogueSource) {
        if (state.catalogueResults.isNotEmpty() && !state.catalogueLoading) {
            runCatching { firstCardFocus.requestFocus() }
        }
    }
    // Smoothly return to the top whenever the user changes pages or switches catalogue tabs.
    LaunchedEffect(state.cataloguePage, state.selectedTab, state.catalogueSource) {
        if (state.catalogueResults.isNotEmpty()) {
            if (reduceMotion) gridState.scrollToItem(0) else gridState.animateScrollToItem(0)
        }
    }
    Column(Modifier.fillMaxSize()) {
        // Reserved 3 dp slot prevents any layout jump when the page-loading bar appears.
        Box(Modifier.fillMaxWidth().height(3.dp)) {
            if (state.isLoadingPage) {
                LumenIndeterminateBar(Modifier.fillMaxWidth())
            }
        }
        state.catalogueError?.let { error ->
            Spacer(Modifier.height(6.dp))
            Text(
                text = error,
                style = LumenType.Caption,
                color = LumenColors.Rose,
            )
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = 268.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(if (state.isLoadingPage) 0.62f else 1f),
            ) {
                itemsIndexed(
                    state.catalogueResults,
                    key = { _, project -> "${project.source}:${project.id}" },
                ) { index, project ->
                    ModCard(state, project, firstCardFocus.takeIf { index == 0 })
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        PaginationBar(state)
    }
}

/**
 * Compact bottom pagination bar shared across every catalogue tab (Mods, Shaders, Resource packs, Datapacks).
 */
@Composable
private fun PaginationBar(state: AppState) {
    val currentPage = state.cataloguePage
    val totalPages = state.catalogueTotalPages
    val totalCount = state.catalogueTotalCount
    val canPrev = currentPage > 1 && !state.isLoadingPage
    val canNext = (state.catalogueHasMore || (totalPages != null && currentPage < totalPages)) && !state.isLoadingPage
    val tokens = remember(currentPage, totalPages, state.catalogueHasMore) {
        paginationTokens(currentPage, totalPages, state.catalogueHasMore)
    }

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(LumenColors.Panel.copy(alpha = 0.72f))
            .border(1.dp, LumenColors.Stroke, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            val statusLine = when {
                state.isLoadingPage -> Localization.format("catalog.loadingPage", currentPage)
                totalPages != null -> Localization.format("catalog.pageOf", currentPage, totalPages)
                else -> Localization.format("catalog.pageNumber", currentPage)
            }
            Text(statusLine, style = LumenType.Caption, color = LumenColors.Text)
            if (totalCount != null) {
                Text(
                    Localization.format("catalog.resultsCount", totalCount),
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted2,
                )
            }
        }

        LumenButton(
            text = Localization.tr("catalog.prevPage"),
            onClick = { state.loadPage(currentPage - 1) },
            primary = false,
            enabled = canPrev,
            height = 32.dp,
            textStyle = LumenType.Caption,
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (token in tokens) {
                when (token) {
                    null -> Text(
                        text = "…",
                        style = LumenType.Caption,
                        color = LumenColors.TextMuted2,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )

                    else -> PaginationPageButton(
                        page = token,
                        selected = token == currentPage,
                        enabled = token != currentPage && !state.isLoadingPage,
                        onClick = { state.loadPage(token) },
                    )
                }
            }
        }

        LumenButton(
            text = Localization.tr("catalog.nextPage"),
            onClick = { state.loadPage(currentPage + 1) },
            primary = false,
            enabled = canNext,
            height = 32.dp,
            textStyle = LumenType.Caption,
        )
    }
}

@Composable
private fun PaginationPageButton(
    page: Int,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (enabled && pressed) 0.97f else 1f,
        animationSpec = pressSpec(),
        label = "page-btn-scale",
    )
    val fill by animateColorAsState(
        targetValue = when {
            selected -> LumenColors.Mint.copy(alpha = 0.18f)
            enabled && hovered -> LumenColors.FillHigh
            else -> LumenColors.FillLow
        },
        animationSpec = tactileSpec(140),
        label = "page-btn-fill",
    )
    val stroke by animateColorAsState(
        targetValue = when {
            selected -> LumenColors.Mint.copy(alpha = 0.65f)
            enabled && hovered -> LumenColors.Mint.copy(alpha = 0.40f)
            else -> LumenColors.Stroke
        },
        animationSpec = tactileSpec(140),
        label = "page-btn-border",
    )
    val labelColor by animateColorAsState(
        targetValue = when {
            selected -> LumenColors.MintBright
            enabled && hovered -> LumenColors.Text
            else -> LumenColors.TextMuted
        },
        animationSpec = tactileSpec(140),
        label = "page-btn-text",
    )
    val shape = RoundedCornerShape(9.dp)
    Box(
        Modifier
            .height(32.dp)
            .widthIn(min = 32.dp)
            .pressScale(scale)
            .clip(shape)
            .background(fill)
            .border(1.dp, stroke, shape)
            .hoverable(interactionSource = interactionSource, enabled = enabled)
            .clickable(
                enabled = enabled,
                indication = null,
                interactionSource = interactionSource,
                onClick = onClick,
            )
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = page.toString(),
            style = LumenType.Caption.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = labelColor,
        )
    }
}

/**
 * Produces a compact list of 1-based page numbers with `null` markers for ellipses.
 * Always keeps page 1, the active neighbourhood, and the last known page reachable in one click.
 */
private fun paginationTokens(current: Int, total: Int?, hasMore: Boolean): List<Int?> {
    if (total != null && total > 0) {
        if (total <= 7) return (1..total).toList()
        val pages = linkedSetOf(1, total)
        for (p in (current - 1)..(current + 1)) {
            if (p in 1..total) pages += p
        }
        if (current <= 3) {
            pages += 2
            pages += 3
        }
        if (current >= total - 2) {
            pages += (total - 2)
            pages += (total - 1)
        }
        val sorted = pages.sorted()
        val out = mutableListOf<Int?>()
        var previous: Int? = null
        for (page in sorted) {
            if (previous != null && page - previous > 1) out += null
            out += page
            previous = page
        }
        return out
    }
    val upper = if (hasMore) current + 1 else current
    if (upper <= 5) return (1..upper).toList()
    val out = mutableListOf<Int?>(1, null)
    for (p in (current - 1).coerceAtLeast(2)..upper) out += p
    return out
}

/**
 * Collapsible web auto-installer panel: paste any Modrinth/CurseForge/direct file URL,
 * open web search in the system browser, or toggle automatic Downloads folder detection.
 */
@Composable
private fun WebInstallBar(state: AppState, currentQuery: String) {
    var expanded by remember { mutableStateOf(false) }
    var urlText by remember { mutableStateOf("") }
    var urlFocused by remember { mutableStateOf(false) }
    val headerInteraction = remember { MutableInteractionSource() }
    val headerHovered by headerInteraction.collectIsHoveredAsState()
    val headerFill by animateColorAsState(
        targetValue = if (headerHovered) LumenColors.FillLow else Color.Transparent,
        animationSpec = tactileSpec(140),
        label = "web-install-header",
    )

    // Clear the pasted link after a successful installation while keeping failed input editable.
    LaunchedEffect(state.webInstallSuccessCount) {
        if (state.webInstallSuccessCount > 0) {
            urlText = ""
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(LumenColors.Panel.copy(alpha = 0.68f))
            .border(1.dp, LumenColors.Stroke, RoundedCornerShape(13.dp)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(headerFill)
                .hoverable(interactionSource = headerInteraction)
                .clickable(
                    indication = null,
                    interactionSource = headerInteraction,
                    onClick = { expanded = !expanded },
                )
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .background(
                        if (state.autoWatchDownloads) LumenColors.Mint else LumenColors.Lavender,
                        CircleShape,
                    ),
            )
            Text(
                text = Localization.tr("webInstall.title"),
                style = LumenType.BodyStrong,
                color = LumenColors.Text,
            )
            if (state.autoWatchDownloads) {
                LumenPill(
                    text = Localization.tr("webInstall.autoWatch"),
                    tone = PillTone.Mint,
                    showDot = true,
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = if (expanded) "▴" else "▾",
                style = LumenType.BodyStrong,
                color = LumenColors.TextMuted,
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(LumenColors.MonoBackground)
                            .border(
                                width = if (urlFocused) 2.dp else 1.dp,
                                color = if (urlFocused) LumenColors.Mint else LumenColors.Stroke,
                                shape = RoundedCornerShape(11.dp),
                            )
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) {
                            if (urlText.isEmpty()) {
                                Text(
                                    text = Localization.tr("webInstall.urlPlaceholder"),
                                    style = LumenType.Caption,
                                    color = LumenColors.TextMuted2,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            }
                            androidx.compose.foundation.text.BasicTextField(
                                value = urlText,
                                onValueChange = { urlText = it },
                                textStyle = LumenType.BodyText.copy(color = LumenColors.Text),
                                cursorBrush = androidx.compose.ui.graphics.SolidColor(LumenColors.Mint),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { urlFocused = it.isFocused }
                                    .onPreviewKeyEvent { event ->
                                        if (event.type == KeyEventType.KeyDown &&
                                            (event.key == Key.Enter || event.key == Key.NumPadEnter) &&
                                            urlText.isNotBlank() &&
                                            !state.webInstallInFlight
                                        ) {
                                            state.installFromUrl(urlText.trim())
                                            true
                                        } else {
                                            false
                                        }
                                    },
                            )
                        }
                        if (urlText.isNotEmpty() && !state.webInstallInFlight) {
                            Spacer(Modifier.width(8.dp))
                            TactileTextAction(
                                text = Localization.format("ui.0204"),
                                style = LumenType.Caption,
                                color = LumenColors.Mint,
                                hoverColor = LumenColors.MintBright,
                                onClick = { urlText = "" },
                            )
                        }
                    }

                    LumenButton(
                        text = if (state.webInstallInFlight) {
                            Localization.tr("webInstall.installing")
                        } else {
                            Localization.tr("webInstall.install")
                        },
                        onClick = { state.installFromUrl(urlText.trim()) },
                        enabled = urlText.isNotBlank() && !state.webInstallInFlight,
                        height = 38.dp,
                        textStyle = LumenType.Caption,
                        snowCap = true,
                    )
                }

                if (state.webInstallInFlight) {
                    LumenIndeterminateBar(Modifier.fillMaxWidth())
                }

                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LumenButton(
                        text = Localization.tr("webInstall.openBrowser"),
                        onClick = { state.openWebSearchInBrowser(currentQuery) },
                        primary = false,
                        height = 34.dp,
                        textStyle = LumenType.Caption,
                    )
                    LumenSwitch(
                        checked = state.autoWatchDownloads,
                        onCheckedChange = state::setAutoWatchDownloads,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = Localization.tr("webInstall.autoWatch"),
                            style = LumenType.Caption.copy(fontWeight = FontWeight.Medium),
                            color = LumenColors.Text,
                        )
                        Text(
                            text = Localization.tr("webInstall.autoWatchHint"),
                            style = LumenType.Caption,
                            color = LumenColors.TextMuted2,
                            maxLines = 2,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModCard(state: AppState, project: ModProject, firstCardFocus: FocusRequester? = null) {
    val installed = state.installedContent.any { item ->
        item.projectId?.equals(project.id, ignoreCase = true) == true ||
            item.title.equals(project.title, ignoreCase = true)
    }
    val inFlight = state.modActionInFlight == project.id
    val accent = accentFor(project.projectType)
    val pillLabel = when (project.projectType) {
        ModProjectType.SHADER -> Localization.format("ui.0205")
        ModProjectType.RESOURCEPACK -> Localization.format("ui.0206")
        ModProjectType.DATAPACK -> Localization.format("datapack.badge")
        ModProjectType.MOD -> null
    }

    LumenCard(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 186.dp)
            .then(
                if (firstCardFocus != null) {
                    Modifier.focusRequester(firstCardFocus).focusable()
                } else {
                    Modifier
                },
            )
            .border(
                width = 1.dp,
                color = if (inFlight) accent.copy(alpha = 0.4f) else Color.Transparent,
                shape = LumenDimens.CardShape,
            ),
        content = {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // The project's own icon from Modrinth/CurseForge; the deterministic gradient
                    // monogram is the fallback when there is no artwork or the fetch fails.
                    RemoteIcon(
                        url = project.iconUrl,
                        title = project.title,
                        accent = accent,
                        projectId = project.id,
                        source = if (project.source == ModSource.MODRINTH) "modrinth" else "curseforge",
                        size = 46.dp,
                        cornerRadius = 13.dp,
                        modifier = Modifier.border(
                            width = 1.dp,
                            color = accent.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(13.dp),
                        ),
                    )
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            project.title,
                            style = LumenType.BodyStrong.copy(fontWeight = FontWeight.SemiBold),
                            color = LumenColors.Text,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "by ${truncateAuthor(project.author)}",
                            style = LumenType.Caption,
                            color = LumenColors.TextMuted2,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                    if (pillLabel != null) {
                        Spacer(Modifier.width(8.dp))
                        LumenPill(text = pillLabel, tone = pillTone(project.projectType))
                    }
                }

                Spacer(Modifier.height(11.dp))

                Text(
                    text = project.description.ifBlank { Localization.format("ui.0207") },
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted,
                    maxLines = 3,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.heightIn(min = 44.dp),
                )

                Spacer(Modifier.weight(1f))
                Spacer(Modifier.height(10.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = formatDownloads(project.downloads),
                        style = LumenType.Caption,
                        color = LumenColors.TextMuted2,
                    )
                    Spacer(Modifier.weight(1f))
                    when {
                        inFlight -> LumenPill(text = Localization.format("ui.0208"), tone = PillTone.Mint, showDot = true)
                        installed -> Row(verticalAlignment = Alignment.CenterVertically) {
                            CheckGlyph(LumenColors.Mint)
                            Spacer(Modifier.width(5.dp))
                            Text(Localization.format("ui.0209"), style = LumenType.Caption, color = LumenColors.Mint)
                        }

                        else -> LumenButton(
                            text = state.strings.install,
                            onClick = { state.installMod(project) },
                            height = 32.dp,
                            textStyle = LumenType.Caption,
                            snowCap = true,
                        )
                    }
                }
            }
            if (inFlight) {
                Spacer(Modifier.height(6.dp))
                LumenIndeterminateBar()
            }
        },
    )
}

// ===========================================================================
// Installed content
// ===========================================================================

@Composable
private fun InstalledPane(state: AppState) {
    val allItems = state.installedContent
    val activeFilter = state.installedTypeFilter
    val items = remember(allItems, activeFilter) {
        if (activeFilter == null) allItems else allItems.filter { it.contentType == activeFilter }
    }
    val updatesByFile = remember(state.modUpdates) {
        state.modUpdates.associateBy { it.logicalFileName.lowercase() }
    }
    val missingDepsByFile = state.dependencyAuditReport?.missingByFile.orEmpty()
    Column(Modifier.fillMaxSize()) {
        ModUpdatesBar(state)
        Spacer(Modifier.height(10.dp))
        ScreenshotsCollapsibleBar(state)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LumenChip(
                text = Localization.format("installed.filterAll", allItems.size),
                selected = activeFilter == null,
                onClick = { state.installedTypeFilter = null },
            )
            LumenChip(
                text = Localization.format("installed.filterMods", allItems.count { it.contentType == ContentType.MOD }),
                selected = activeFilter == ContentType.MOD,
                onClick = { state.installedTypeFilter = ContentType.MOD },
            )
            LumenChip(
                text = Localization.format("installed.filterShaders", allItems.count { it.contentType == ContentType.SHADER }),
                selected = activeFilter == ContentType.SHADER,
                onClick = { state.installedTypeFilter = ContentType.SHADER },
            )
            LumenChip(
                text = Localization.format("installed.filterResourcepacks", allItems.count { it.contentType == ContentType.RESOURCEPACK }),
                selected = activeFilter == ContentType.RESOURCEPACK,
                onClick = { state.installedTypeFilter = ContentType.RESOURCEPACK },
            )
            val dpCount = allItems.count { it.contentType == ContentType.DATAPACK }
            if (dpCount > 0 || activeFilter == ContentType.DATAPACK) {
                LumenChip(
                    text = Localization.format("installed.filterDatapacks", dpCount),
                    selected = activeFilter == ContentType.DATAPACK,
                    onClick = { state.installedTypeFilter = ContentType.DATAPACK },
                )
            }
            Spacer(Modifier.weight(1f))
            val folderTarget = when (activeFilter) {
                ContentType.SHADER -> ContentType.SHADER to "instanceContent.openShadersFolder"
                ContentType.RESOURCEPACK -> ContentType.RESOURCEPACK to "instanceContent.openResourcepacksFolder"
                else -> ContentType.MOD to "instanceContent.openModsFolder"
            }
            if (state.selectedInstance != null) {
                LumenButton(
                    text = Localization.tr(folderTarget.second),
                    onClick = { state.openContentFolder(folderTarget.first) },
                    primary = false,
                    height = 30.dp,
                    textStyle = LumenType.Caption,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        when {
            state.installedContentLoading && allItems.isEmpty() -> LoadingPane(state)

            items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        Localization.format("ui.0210"),
                        style = LumenType.BodyText,
                        color = LumenColors.TextMuted,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        Localization.format("ui.0211"),
                        style = LumenType.Caption,
                        color = LumenColors.TextMuted2,
                    )
                }
            }

            else -> {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        Localization.format("ui.0212", items.size),
                        style = LumenType.Caption,
                        color = LumenColors.TextMuted,
                        modifier = Modifier.weight(1f),
                    )
                    // One update check per content kind, with the compatibility check that kind uses.
                    for (type in ContentType.entries) {
                        if (type == ContentType.MOD) continue
                        LumenButton(
                            text = Localization.format("ui.0213", type.localizedPluralLabel()),
                            onClick = { state.checkContentUpdates(type) },
                            primary = false,
                            height = 32.dp,
                            textStyle = LumenType.Caption,
                            snowCap = true,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 300.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) {
                    items(items, key = { "${it.contentType.token}:${it.fileName}" }) { item ->
                        val pendingUpdate = if (item.contentType == ContentType.MOD) {
                            updatesByFile[item.fileName.lowercase()]
                        } else {
                            null
                        }
                        val missingLibs = if (item.contentType == ContentType.MOD) {
                            missingDepsByFile[item.fileName.lowercase()].orEmpty()
                        } else {
                            emptyList()
                        }
                        InstalledRow(
                            state = state,
                            item = item,
                            availableUpdateVersion = pendingUpdate?.targetVersion?.versionNumber,
                            missingDependencies = missingLibs,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModUpdatesBar(state: AppState) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(LumenColors.Panel.copy(alpha = 0.72f))
            .border(1.dp, LumenColors.Stroke, RoundedCornerShape(13.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LumenButton(
                text = if (state.modUpdatesChecking) {
                    Localization.tr("modUpdate.checking")
                } else {
                    Localization.tr("modUpdate.checkButton")
                },
                onClick = state::checkModUpdatesForInstance,
                primary = false,
                enabled = state.selectedInstance != null && !state.modUpdatesChecking && !state.modBatchUpdating,
                height = 34.dp,
                textStyle = LumenType.Caption,
                snowCap = true,
            )
            LumenButton(
                text = if (state.dependencyAuditChecking) {
                    Localization.tr("deps.checking")
                } else {
                    Localization.tr("deps.checkButton")
                },
                onClick = state::checkInstalledModDependencies,
                primary = false,
                enabled = state.selectedInstance != null &&
                    !state.dependencyAuditChecking &&
                    !state.dependencyAuditInstalling &&
                    !state.modBatchUpdating,
                height = 34.dp,
                textStyle = LumenType.Caption,
                snowCap = true,
            )
            if (state.modUpdates.isNotEmpty()) {
                LumenButton(
                    text = Localization.format("modUpdate.updateAllCount", state.modUpdates.size),
                    onClick = state::updateAllMods,
                    enabled = !state.modBatchUpdating && !state.modUpdatesChecking,
                    height = 34.dp,
                    textStyle = LumenType.Caption,
                    snowCap = true,
                )
            }
            if (state.latestModBackupDir != null) {
                LumenButton(
                    text = Localization.tr("modUpdate.rollback"),
                    onClick = state::rollbackModUpdates,
                    primary = false,
                    enabled = !state.modBatchUpdating,
                    height = 34.dp,
                    textStyle = LumenType.Caption,
                )
                LumenButton(
                    text = Localization.tr("modUpdate.openBackupFolder"),
                    onClick = state::openModBackupsFolder,
                    primary = false,
                    height = 34.dp,
                    textStyle = LumenType.Caption,
                )
            }
            LumenButton(
                text = Localization.tr("share.shareButton"),
                onClick = state::openShareModpackDialog,
                primary = false,
                enabled = state.selectedInstance != null && !state.modBatchUpdating,
                height = 34.dp,
                textStyle = LumenType.Caption,
            )
            LumenButton(
                text = Localization.tr("share.importButton"),
                onClick = state::openImportShareDialog,
                primary = false,
                enabled = !state.importShareBusy,
                height = 34.dp,
                textStyle = LumenType.Caption,
            )
            Spacer(Modifier.weight(1f))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = Localization.tr("modUpdate.autoBackupWorlds"),
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted,
                )
                LumenSwitch(
                    checked = state.backupWorldsBeforeModUpdate,
                    onCheckedChange = state::setBackupWorldsBeforeModUpdate,
                    enabled = !state.modBatchUpdating,
                )
            }
        }
        val selectedInst = state.selectedInstance
        val linkedShareCode = selectedInst?.shareCode?.takeIf { it.isNotBlank() }
        if (selectedInst != null && linkedShareCode != null) {
            val localShareVersion = selectedInst.shareVersion ?: 1
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(LumenColors.Mint.copy(alpha = 0.08f))
                    .border(1.dp, LumenColors.Mint.copy(alpha = 0.30f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .clip(LumenDimens.PillShape)
                        .clickable { state.copyShareCodeToClipboard(linkedShareCode) },
                ) {
                    LumenPill(
                        text = Localization.format("share.codeBadge", linkedShareCode, localShareVersion),
                        tone = PillTone.Mint,
                        showDot = true,
                    )
                }
                if (selectedInst.isShareOwner) {
                    LumenButton(
                        text = if (state.shareUpdateBusy) {
                            Localization.tr("share.updatingCode")
                        } else {
                            Localization.format("share.updateCodeButton", localShareVersion)
                        },
                        onClick = state::updateSharedModpackCode,
                        enabled = !state.shareUpdateBusy && !state.modBatchUpdating,
                        height = 30.dp,
                        textStyle = LumenType.Caption,
                        snowCap = true,
                    )
                } else {
                    LumenButton(
                        text = Localization.tr("share.checkSyncButton"),
                        onClick = state::checkShareSyncUpdates,
                        enabled = !state.shareSyncChecking && !state.shareSyncBusy && !state.modBatchUpdating,
                        height = 30.dp,
                        textStyle = LumenType.Caption,
                        snowCap = true,
                    )
                }
                Spacer(Modifier.weight(1f))
            }
        }
        val auditReport = state.dependencyAuditReport
        if (auditReport != null && !auditReport.allSatisfied) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(LumenColors.Amber.copy(alpha = 0.12f))
                    .border(1.dp, LumenColors.Amber.copy(alpha = 0.40f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = Localization.format(
                        "deps.missingSummaryTitle",
                        auditReport.missing.size,
                        auditReport.missing.joinToString(", ") { it.title },
                    ),
                    style = LumenType.Caption,
                    color = LumenColors.Amber,
                    modifier = Modifier.weight(1f),
                )
                if (auditReport.fixableCount > 0) {
                    LumenButton(
                        text = if (state.dependencyAuditInstalling) {
                            Localization.tr("deps.installing")
                        } else {
                            Localization.format("deps.installAllButton", auditReport.fixableCount)
                        },
                        onClick = state::installMissingModDependencies,
                        enabled = !state.dependencyAuditInstalling && !state.modBatchUpdating,
                        height = 30.dp,
                        textStyle = LumenType.Caption,
                        snowCap = true,
                    )
                }
            }
        }
        val status = state.modBatchStatusText
        if (state.modUpdatesChecking || state.modBatchUpdating || state.dependencyAuditChecking || state.dependencyAuditInstalling || !status.isNullOrBlank()) {
            val progress = state.modBatchProgress
            if (progress != null && state.modBatchUpdating) {
                LumenProgressBar(progress, Modifier.fillMaxWidth())
            } else if (state.modUpdatesChecking || state.modBatchUpdating || state.dependencyAuditChecking || state.dependencyAuditInstalling) {
                LumenIndeterminateBar(Modifier.fillMaxWidth())
            }
            if (!status.isNullOrBlank()) {
                Text(status, style = LumenType.Caption, color = LumenColors.TextMuted)
            }
        }
    }
}

@Composable
private fun InstalledRow(
    state: AppState,
    item: InstalledContent,
    availableUpdateVersion: String? = null,
    missingDependencies: List<String> = emptyList(),
) {
    val accent = accentFor(item.contentType.toProjectType())
    val contentAlpha = if (item.enabled) 1f else 0.50f
    val borderColor = when {
        missingDependencies.isNotEmpty() -> LumenColors.Amber.copy(alpha = 0.55f)
        !item.enabled -> LumenColors.Stroke.copy(alpha = 0.55f)
        else -> LumenColors.Stroke
    }
    val versionLabel = buildString {
        item.versionNumber?.let {
            append(it)
            append(" · ")
        }
        append(sourceLabel(item.source))
        if (item.orphan) append(Localization.format("ui.0214"))
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(LumenColors.Panel.copy(alpha = if (item.enabled) 0.7f else 0.42f))
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RemoteIcon(
            url = null,
            title = item.title,
            accent = accent,
            projectId = item.projectId ?: item.fileName,
            source = item.source ?: "modrinth",
            size = 46.dp,
            cornerRadius = 13.dp,
            modifier = Modifier
                .alpha(contentAlpha)
                .border(
                    width = 1.dp,
                    color = accent.copy(alpha = 0.22f),
                    shape = RoundedCornerShape(13.dp),
                ),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).alpha(contentAlpha)) {
            Text(
                item.title,
                style = LumenType.BodyText,
                color = if (item.enabled) LumenColors.Text else LumenColors.TextMuted,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            Text(
                versionLabel,
                style = LumenType.Caption,
                color = LumenColors.TextMuted2,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            val fileSubtitle = item.worldName?.let {
                "${Localization.format("datapack.worldPrefix", it)} · ${item.fileName.substringAfterLast('/')}"
            } ?: if (item.enabled) item.fileName else "${item.fileName}.disabled"
            Text(
                fileSubtitle,
                style = LumenType.Caption.copy(color = LumenColors.TextMuted2),
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            if (missingDependencies.isNotEmpty()) {
                Text(
                    text = Localization.format("deps.missingForMod", missingDependencies.joinToString(", ")),
                    style = LumenType.Caption,
                    color = LumenColors.Amber,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
        if (availableUpdateVersion != null) {
            LumenPill(
                text = "\u2192 $availableUpdateVersion",
                tone = PillTone.Amber,
                showDot = true,
            )
            Spacer(Modifier.width(8.dp))
        }
        LumenPill(text = item.contentType.localizedLabel(), tone = pillTone(item.contentType))
        Spacer(Modifier.width(10.dp))
        Text(
            text = if (item.enabled) Localization.tr("modToggle.on") else Localization.tr("modToggle.off"),
            style = LumenType.Caption,
            color = if (item.enabled) LumenColors.Mint else LumenColors.TextMuted2,
        )
        Spacer(Modifier.width(6.dp))
        LumenSwitch(
            checked = item.enabled,
            onCheckedChange = { state.setContentEnabled(item, it) },
        )
        Spacer(Modifier.width(10.dp))
        LumenButton(
            text = Localization.format("ui.0215"),
            onClick = { state.updateContent(item) },
            primary = false,
            height = 30.dp,
            textStyle = LumenType.Caption,
        )
        Spacer(Modifier.width(8.dp))
        TactileTextAction(
            text = Localization.format("ui.0216"),
            style = LumenType.Caption,
            color = LumenColors.Rose,
            hoverColor = LumenColors.Text,
            onClick = { state.removeContent(item) },
        )
    }
}

// ===========================================================================
// Empty and loading states
// ===========================================================================

@Composable
private fun LoadingPane(state: AppState) {
    val skeletonRows = when (state.selectedTab) {
        INSTALLED_TAB -> 6
        else -> 8
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LumenIndeterminateBar()
        Spacer(Modifier.height(4.dp))
        Text(
            if (state.selectedTab == INSTALLED_TAB) Localization.format("ui.0217") else Localization.format("ui.0218"),
            style = LumenType.Caption,
            color = LumenColors.TextMuted,
        )
        // A skeleton of the real card shape, so the layout does not jump when content arrives.
        repeat(skeletonRows) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(LumenColors.Panel.copy(alpha = 0.45f)),
            )
        }
    }
}

@Composable
private fun EmptyCatalogue(state: AppState, filterActive: Boolean) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(10.dp).background(LumenColors.TextMuted, CircleShape))
            Spacer(Modifier.height(12.dp))
            Text(
                text = when {
                    filterActive -> Localization.format("ui.0219")
                    else -> Localization.format("ui.0220")
                },
                style = LumenType.BodyText,
                color = LumenColors.TextMuted,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (filterActive) {
                    Localization.format("ui.0221")
                } else {
                    Localization.format("ui.0222")
                },
                style = LumenType.Caption,
                color = LumenColors.TextMuted2,
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (filterActive) {
                    LumenButton(
                        text = Localization.format("ui.0223"),
                        onClick = {
                            state.catalogueQuery = ""
                            state.searchCatalogue(force = true)
                        },
                        primary = false,
                        height = 34.dp,
                    )
                }
                LumenButton(
                    text = if (state.catalogueSource == ModSource.MODRINTH) {
                        Localization.format("ui.0190")
                    } else {
                        Localization.format("ui.0189")
                    },
                    onClick = {
                        state.selectCatalogueSource(
                            if (state.catalogueSource == ModSource.MODRINTH) {
                                ModSource.CURSEFORGE
                            } else {
                                ModSource.MODRINTH
                            },
                        )
                    },
                    primary = false,
                    height = 34.dp,
                )
            }
        }
    }
}

@Composable
private fun MessagePane(
    text: String,
    isError: Boolean,
    retryLabel: String? = null,
    onRetry: (() -> Unit)? = null,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (isError) {
                Box(Modifier.size(10.dp).background(LumenColors.Rose, CircleShape))
                Spacer(Modifier.height(12.dp))
            }
            Text(
                text,
                style = LumenType.BodyText,
                color = if (isError) LumenColors.Rose else LumenColors.TextMuted,
            )
            if (isError && retryLabel != null && onRetry != null) {
                Spacer(Modifier.height(14.dp))
                LumenButton(
                    text = retryLabel,
                    onClick = onRetry,
                    primary = false,
                    height = 34.dp,
                )
            }
        }
    }
}

// ===========================================================================
// Helpers
// ===========================================================================

private fun accentFor(type: ModProjectType): Color = when (type) {
    ModProjectType.SHADER -> LumenColors.Lavender
    ModProjectType.RESOURCEPACK -> LumenColors.Amber
    ModProjectType.DATAPACK -> LumenColors.Mint
    ModProjectType.MOD -> LumenColors.Mint
}

private fun pillTone(type: ModProjectType): PillTone = when (type) {
    ModProjectType.SHADER -> PillTone.Lavender
    ModProjectType.RESOURCEPACK -> PillTone.Amber
    ModProjectType.DATAPACK -> PillTone.Mint
    ModProjectType.MOD -> PillTone.Mint
}

private fun ContentType.toProjectType(): ModProjectType = when (this) {
    ContentType.MOD -> ModProjectType.MOD
    ContentType.SHADER -> ModProjectType.SHADER
    ContentType.RESOURCEPACK -> ModProjectType.RESOURCEPACK
    ContentType.DATAPACK -> ModProjectType.DATAPACK
}

private fun ContentType.localizedLabel(): String = when (this) {
    ContentType.MOD -> Localization.tr("contentType.mod")
    ContentType.SHADER -> Localization.tr("contentType.shader")
    ContentType.RESOURCEPACK -> Localization.tr("contentType.resourcepack")
    ContentType.DATAPACK -> Localization.tr("contentType.datapack")
}

private fun ContentType.localizedPluralLabel(): String = when (this) {
    ContentType.MOD -> Localization.tr("contentType.modsPlural")
    ContentType.SHADER -> Localization.tr("contentType.shadersPlural")
    ContentType.RESOURCEPACK -> Localization.tr("contentType.resourcepacksPlural")
    ContentType.DATAPACK -> Localization.tr("contentType.datapacksPlural")
}

private fun pillTone(type: ContentType): PillTone = pillTone(type.toProjectType())

private fun sourceLabel(source: String?): String = when (source?.trim()?.uppercase()) {
    "MODRINTH" -> "Modrinth"
    "CURSEFORGE" -> "CurseForge"
    else -> Localization.format("ui.0224")
}

/** Authors longer than the card can hold are cut with an ellipsis, never wrapped onto a second line. */
private fun truncateAuthor(author: String): String {
    val value = author.ifBlank { "unknown" }
    return if (value.length > 22) value.take(21).trimEnd() + "…" else value
}

@Composable
private fun CheckGlyph(color: Color) {
    Box(
        Modifier
            .size(12.dp)
            .drawBehind {
                val w = 2.2.dp.toPx()
                drawLine(color, Offset(size.width * 0.15f, size.height * 0.55f), Offset(size.width * 0.4f, size.height * 0.85f), strokeWidth = w, cap = StrokeCap.Round)
                drawLine(color, Offset(size.width * 0.4f, size.height * 0.85f), Offset(size.width * 0.9f, size.height * 0.15f), strokeWidth = w, cap = StrokeCap.Round)
            },
    )
}

private fun formatDownloads(count: Long): String = when {
    count >= 1_000_000 -> Localization.format("ui.0225", count / 1_000_000.0)
    count >= 1_000 -> Localization.format("ui.0226", count / 1_000.0)
    else -> count.toString()
}
