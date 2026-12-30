package com.lumen.launcher.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.lumen.launcher.ui.components.LumenButton
import com.lumen.launcher.ui.components.LumenCard
import com.lumen.launcher.ui.components.LumenPill
import com.lumen.launcher.ui.components.PillTone
import com.lumen.launcher.ui.i18n.Localization
import com.lumen.launcher.ui.theme.LumenColors
import com.lumen.launcher.ui.theme.LumenDimens
import com.lumen.launcher.ui.theme.LumenType

/**
 * Microsoft sign-in, matching the two-pane login card in the mockup.
 *
 * The password is *never* typed here: the launcher obtains a device code, shows it, and the
 * user authorizes on Microsoft's own page. [onSignIn] starts that flow; [deviceCode] arrives
 * from the auth service and the numbered steps update in place.
 */
@Composable
fun LoginScreen(
    deviceCode: String?,
    verificationUri: String?,
    onSignIn: () -> Unit,
    onOffline: (String) -> Unit,
    signInError: String?,
    modifier: Modifier = Modifier,
) {
    var nickname by remember { mutableStateOf("") }
    var showOffline by remember { mutableStateOf(false) }
    val codeReceived = deviceCode != null

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                // Keep the outer stop translucent so the shell backdrop and full-window snow
                // remain visible behind the sign-in card instead of being painted over.
                Brush.radialGradient(
                    listOf(LumenColors.MintGlow.copy(alpha = 0.20f), Color.Transparent),
                    radius = 900f,
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        LumenCard(modifier = Modifier.width(760.dp)) {
            Row(modifier = Modifier.fillMaxWidth()) {
                // Left pane — the call to action.
                Column(
                    modifier = Modifier
                        .weight(1.05f)
                        .padding(38.dp, 36.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Column {
                        Text(Localization.tr("login.step"), style = LumenType.Crumb)
                        Text(
                            Localization.tr("login.title"),
                            style = LumenType.ScreenTitle,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        Text(
                            Localization.tr("login.hint"),
                            style = LumenType.BodyText,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }

                    if (codeReceived && verificationUri != null) {
                        LumenPill(
                            text = verificationUri,
                            tone = PillTone.Mint,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }

                    LumenButton(
                        text = if (codeReceived) Localization.tr("login.waiting") else Localization.strings.signIn,
                        onClick = onSignIn,
                        enabled = !codeReceived,
                        leadingIcon = { MicrosoftMark() },
                        modifier = Modifier.align(Alignment.Start),
                        snowCap = true,
                    )

                    if (signInError != null) {
                        Text(signInError, style = LumenType.Caption.copy(color = LumenColors.Rose))
                    }

                    Spacer(Modifier.height(4.dp))

                    AnimatedVisibility(visible = showOffline, enter = fadeIn(), exit = fadeOut()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = nickname,
                                onValueChange = { nickname = it.take(16) },
                                label = { Text(Localization.tr("login.nickname"), style = LumenType.Caption) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                colors = TextFieldDefaults.colors(
                                    focusedTextColor = LumenColors.Text,
                                    unfocusedTextColor = LumenColors.Text,
                                    focusedContainerColor = LumenColors.FillLow,
                                    unfocusedContainerColor = LumenColors.FillLow,
                                    focusedIndicatorColor = LumenColors.Mint,
                                    unfocusedIndicatorColor = LumenColors.Stroke2,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onKeyEvent { false },
                            )
                            LumenButton(
                                text = Localization.tr("login.offline"),
                                onClick = { onOffline(nickname.trim()) },
                                primary = false,
                                enabled = nickname.length in 3..16,
                                modifier = Modifier.align(Alignment.Start),
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        Text(
                            if (showOffline) "Microsoft" else Localization.tr("login.offlineBadge"),
                            style = LumenType.Caption.copy(color = LumenColors.Mint),
                            modifier = Modifier.noRippleClickable { showOffline = !showOffline },
                        )
                        Text("·", style = LumenType.Caption)
                        Text(Localization.tr("login.noPasswords"), style = LumenType.Caption)
                    }
                }

                // Right pane — numbered device-code steps.
                Column(
                    modifier = Modifier
                        .weight(0.95f)
                        .background(
                            Brush.radialGradient(
                                listOf(LumenColors.Lavender.copy(alpha = 0.12f), LumenColors.Bg2),
                                radius = 500f,
                            ),
                        )
                        .padding(34.dp, 30.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalAlignment = Alignment.Start,
                ) {
                    Step(
                        number = 1,
                        title = Localization.tr("login.openingBrowser"),
                        description = Localization.tr("login.browserOpened"),
                        done = true,
                    )
                    Step(
                        number = 2,
                        title = Localization.tr("login.enterCode"),
                        description = Localization.tr("login.codeValid"),
                        done = codeReceived,
                    ) {
                        if (deviceCode != null) {
                            Text(
                                deviceCode,
                                style = LumenType.Code,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(LumenColors.MintDim.copy(alpha = 0.2f), LumenDimens.ChipShape)
                                    .padding(14.dp, 14.dp),
                            )
                        }
                    }
                    Step(
                        number = 3,
                        title = Localization.tr("login.returnToLauncher"),
                        description = Localization.tr("login.profileSynced"),
                        done = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun Step(
    number: Int,
    title: String,
    description: String,
    done: Boolean,
    extra: (@Composable () -> Unit)? = null,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .background(
                    if (done) LumenColors.Mint else LumenColors.FillLow,
                    androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                number.toString(),
                style = LumenType.Caption.copy(
                    color = if (done) LumenColors.OnMint else LumenColors.TextMuted,
                ),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = LumenType.BodyStrong)
            Text(description, style = LumenType.Caption, modifier = Modifier.padding(top = 2.dp))
            if (extra != null) {
                Spacer(Modifier.height(4.dp))
                extra()
            }
        }
    }
}

@Composable
private fun MicrosoftMark() {
    Row(modifier = Modifier.width(16.dp)) {
        Box(Modifier.size(7.dp).background(LumenColors.OnMint))
        Spacer(Modifier.width(1.dp))
        Column {
            Box(Modifier.size(7.dp).background(LumenColors.OnMint))
            Spacer(Modifier.height(1.dp))
            Box(Modifier.size(7.dp).background(LumenColors.OnMint))
        }
    }
}

private fun Modifier.noRippleClickable(onClick: () -> Unit): Modifier = this.then(
    clickable(
        interactionSource = MutableInteractionSource(),
        indication = null,
        onClick = onClick,
    ),
)