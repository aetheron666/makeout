package com.makeout.app.feature.auth

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.makeout.app.R
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutRadius
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.GlassIconButton
import com.makeout.app.core.designsystem.component.MakeOutBackground
import com.makeout.app.core.designsystem.component.MakeOutLogo
import com.makeout.app.core.designsystem.component.MakeOutTextField
import com.makeout.app.core.designsystem.component.makeOutTextFieldColors
import com.makeout.app.core.designsystem.component.NeonButton
import com.makeout.app.core.designsystem.component.clickableNoRipple
import com.makeout.app.core.designsystem.component.safeDrawingPadding
import com.makeout.app.feature.legal.LegalDoc
import com.makeout.app.feature.legal.openLegal
import kotlinx.coroutines.delay

/**
 * Email → OTP sign-in.
 *
 * Back policy (single source of truth, no nested handlers):
 *  - keyboard open  → first back hides the keyboard only;
 *  - OTP pending    → back never leaves the flow, it shows a short hint;
 *  - email step     → back returns to the welcome screen.
 * The pending email and countdown live in SavedStateHandle, so rotation and
 * process recreation land back on the OTP screen with the address intact.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuthScreen(
    onBack: () -> Unit,
    onAuthenticated: () -> Unit,
    onOpenLegalDoc: (LegalDoc) -> Unit,
    viewModel: AuthViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val palette = LocalMakeOutPalette.current
    val keyboard = LocalSoftwareKeyboardController.current
    val imeVisible = androidx.compose.foundation.layout.WindowInsets.isImeVisible
    var stayNotice by rememberSaveable { mutableStateOf(false) }

    // Cooldowns are persisted as absolute expiry timestamps. Recompute them
    // whenever the screen comes back to the foreground instead of trusting a
    // timer that was frozen while the app was backgrounded. This never sends a
    // request; only an explicit button tap can do that.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshCooldownNow()
    }

    BackHandler {
        when {
            imeVisible -> keyboard?.hide()
            state.onOtpStep -> stayNotice = true
            else -> onBack()
        }
    }

    LaunchedEffect(stayNotice) {
        if (stayNotice) {
            delay(2_600)
            stayNotice = false
        }
    }

    // Persist the session, then hand control back to the shell. A short hold lets
    // the success animation land instead of flashing straight to the feed.
    LaunchedEffect(state.verified) {
        if (state.verified) {
            delay(850)
            onAuthenticated()
        }
    }

    MakeOutBackground {
        Column(
            Modifier
                .fillMaxSize()
                // One real inset source for status bar, cutout, navigation and
                // IME. The scroll view lives inside it, so the keyboard never
                // double-counts the navigation bar.
                .safeDrawingPadding(),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp),
            ) {
                Spacer(Modifier.height(24.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
                Spacer(Modifier.weight(1f))
                MakeOutLogo(size = 34.dp)
            }

            Spacer(Modifier.height(30.dp))

            if (state.onOtpStep || state.verified) {
                OtpStep(
                    state = state,
                    stayNotice = stayNotice,
                    onCodeChange = viewModel::onCodeChange,
                    onVerify = viewModel::verifyCode,
                    onResend = viewModel::requestCode,
                    onChangeEmail = viewModel::backToEmail,
                )
            } else {
                EmailStep(
                    state = state,
                    onEmailChange = viewModel::onEmailChange,
                    onSend = viewModel::requestCode,
                    onGoogle = viewModel::signInWithGoogle,
                    onOpenLegalDoc = onOpenLegalDoc,
                )
            }

            AnimatedVisibility(visible = state.error != null && !state.verified) {
                Box(
                    Modifier
                        .padding(top = 16.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MakeOutColors.Danger.copy(alpha = 0.10f))
                        .border(1.dp, MakeOutColors.Danger.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                        .padding(14.dp),
                ) {
                    Text(
                        state.error.orEmpty(),
                        style = MakeOutTypography.bodySmall,
                        color = MakeOutColors.Danger,
                    )
                }
            }

            Spacer(Modifier.height(26.dp))
            LegalConsent(onOpenLegalDoc = onOpenLegalDoc)
                Spacer(Modifier.height(28.dp))
            }
        }

        // Success beat, on top of the form while the session is persisted.
        AnimatedVisibility(
            visible = state.verified,
            enter = fadeIn(tween(180)) + scaleIn(tween(220), initialScale = 0.7f),
            modifier = Modifier.align(Alignment.Center),
        ) {
            SuccessBurst()
        }
    }
}

@Composable
private fun EmailStep(
    state: AuthViewModel.UiState,
    onEmailChange: (String) -> Unit,
    onSend: () -> Unit,
    onGoogle: () -> Unit,
    onOpenLegalDoc: (LegalDoc) -> Unit,
) {
    val palette = LocalMakeOutPalette.current
    // The error banner already carries the same text when a request was just
    // blocked; avoid showing the countdown twice.
    val cooldownNote = state.cooldownMessage?.takeIf { it != state.error }
    Column {
        Text(
            "Welcome\nback.",
            style = MakeOutTypography.displayMedium,
            color = palette.textPrimary,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Sign in to keep the conversation going.",
            style = MakeOutTypography.bodyLarge,
            color = palette.textSecondary,
        )
        Spacer(Modifier.height(30.dp))

        GoogleButton(
            enabled = !state.loading,
            loading = state.googleLoading,
            onClick = onGoogle,
        )
        Spacer(Modifier.height(22.dp))
        OrDivider()
        Spacer(Modifier.height(22.dp))

        AuthTextField(
            value = state.email,
            onValueChange = onEmailChange,
            label = "Email",
            placeholder = "you@example.com",
            keyboardType = KeyboardType.Email,
            enabled = !state.loading,
        )
        Spacer(Modifier.height(18.dp))
        NeonButton(
            text = if (state.cooldownSeconds > 0) {
                "Try again in ${CooldownFormatter.human(state.cooldownSeconds)}"
            } else {
                "Send code"
            },
            onClick = onSend,
            enabled = state.canSendCode,
            loading = state.step == AuthState.SendingOtp,
            brush = Brush.horizontalGradient(listOf(MakeOutColors.Cyan, Color(0xFF39E4F5))),
            contentColor = MakeOutColors.Black,
        )
        if (cooldownNote != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                cooldownNote,
                style = MakeOutTypography.labelSmall,
                color = palette.textTertiary,
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "We'll email you a 6-digit code — no password to remember.",
            style = MakeOutTypography.labelSmall,
            color = palette.textTertiary,
        )
    }
}

@Composable
private fun OtpStep(
    state: AuthViewModel.UiState,
    stayNotice: Boolean,
    onCodeChange: (String) -> Unit,
    onVerify: () -> Unit,
    onResend: () -> Unit,
    onChangeEmail: () -> Unit,
) {
    val palette = LocalMakeOutPalette.current
    Column {
        Text(
            "Check your\ninbox.",
            style = MakeOutTypography.displayMedium,
            color = palette.textPrimary,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Enter the 6-digit code we sent to",
            style = MakeOutTypography.bodyLarge,
            color = palette.textSecondary,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(MakeOutRadius.pill))
                .background(palette.chipBackground)
                .border(1.dp, palette.outline, RoundedCornerShape(MakeOutRadius.pill))
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Icon(Icons.Rounded.Email, null, tint = palette.iconSecondary, modifier = Modifier.size(15.dp))
            Text(state.email, style = MakeOutTypography.labelMedium, color = palette.textPrimary)
        }

        Spacer(Modifier.height(26.dp))
        OtpInput(
            value = state.code,
            onValueChange = onCodeChange,
            isError = state.error != null,
            enabled = state.step != AuthState.VerifyingOtp,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(18.dp))

        NeonButton(
            text = if (state.step == AuthState.VerifyingOtp) "Verifying" else "Verify code",
            onClick = onVerify,
            enabled = state.canVerify,
            loading = state.step == AuthState.VerifyingOtp,
        )

        if (state.verifyCooldownMessage != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                state.verifyCooldownMessage.orEmpty(),
                style = MakeOutTypography.labelSmall,
                color = palette.textTertiary,
            )
        }

        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onChangeEmail, enabled = !state.loading) {
                Text(
                    "Change email",
                    color = palette.textSecondary,
                    style = MakeOutTypography.labelMedium,
                )
            }
            TextButton(onClick = onResend, enabled = state.cooldownSeconds == 0 && !state.loading) {
                Text(
                    if (state.cooldownSeconds > 0) {
                        "Resend in ${CooldownFormatter.human(state.cooldownSeconds)}"
                    } else {
                        "Resend code"
                    },
                    color = if (state.cooldownSeconds > 0) palette.textTertiary else MakeOutColors.Cyan,
                    style = MakeOutTypography.labelMedium,
                )
            }
        }

        AnimatedVisibility(visible = state.info != null) {
            Text(
                text = state.info.orEmpty(),
                style = MakeOutTypography.bodySmall,
                color = palette.textSecondary,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        AnimatedVisibility(visible = stayNotice) {
            Row(
                Modifier
                    .padding(top = 14.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.chipBackground)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("🔒", style = MakeOutTypography.labelMedium)
                Text(
                    "Complete verification to continue.",
                    style = MakeOutTypography.labelSmall,
                    color = palette.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun SuccessBurst() {
    val scale by animateFloatAsState(
        targetValue = 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "authSuccessScale",
    )
    Box(
        Modifier
            .size(112.dp)
            .scale(scale)
            .clip(CircleShape)
            .background(MakeOutColors.Success.copy(alpha = 0.14f))
            .border(1.dp, MakeOutColors.Success.copy(alpha = 0.45f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.Check,
            contentDescription = "Verified",
            tint = MakeOutColors.Success,
            modifier = Modifier.size(48.dp),
        )
    }
}

/**
 * The standard Google identity button: white surface, hairline border, the
 * official four-colour G and black text. It is intentionally identical in both
 * app themes — Google's brand guidance does not invert, and white-on-white with
 * a border still reads correctly on a dark page. It drives the real Credential
 * Manager flow; there is no fake or simulated sign-in path.
 */
@Composable
private fun GoogleButton(enabled: Boolean, loading: Boolean, onClick: () -> Unit) {
    val palette = LocalMakeOutPalette.current
    Box(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(MakeOutRadius.pill))
            .background(MakeOutColors.White)
            .border(1.dp, palette.outlineStrong, RoundedCornerShape(MakeOutRadius.pill))
            .clickableNoRipple(enabled && !loading, remember { MutableInteractionSource() }, onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                color = GoogleInk,
                strokeWidth = 2.dp,
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_google_g),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    "Continue with Google",
                    style = MakeOutTypography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = GoogleInk,
                )
            }
        }
    }
}

/** Google's own button ink, used on the white button in both themes. */
private val GoogleInk = Color(0xFF1F1F1F)

/**
 * Consent line under the sign-in options. Both documents are real, reachable
 * links — visually distinct (underlined, brand coloured) from body copy.
 */
@Composable
private fun LegalConsent(onOpenLegalDoc: (LegalDoc) -> Unit) {
    val palette = LocalMakeOutPalette.current
    val context = LocalContext.current
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "By continuing, you agree to our Terms & Conditions and acknowledge our Privacy Policy. " +
                "You confirm you are 18 or older.",
            style = MakeOutTypography.labelSmall,
            color = palette.textTertiary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LegalLink("Terms & Conditions") { doc -> openLegal(context, doc, onOpenLegalDoc) }
            Text("·", style = MakeOutTypography.labelSmall, color = palette.textTertiary)
            LegalLink("Privacy Policy") { doc -> openLegal(context, doc, onOpenLegalDoc) }
        }
    }
}

@Composable
private fun LegalLink(text: String, onClick: (LegalDoc) -> Unit) {
    val palette = LocalMakeOutPalette.current
    val doc = if (text.startsWith("Terms")) LegalDoc.TERMS else LegalDoc.PRIVACY
    Text(
        text = text,
        style = MakeOutTypography.labelSmall.copy(
            textDecoration = TextDecoration.Underline,
            fontWeight = FontWeight.SemiBold,
        ),
        color = if (palette.dark) MakeOutColors.PinkSoft else MakeOutColors.PinkDeep,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickableNoRipple(true, remember { MutableInteractionSource() }) { onClick(doc) }
            .padding(horizontal = 2.dp, vertical = 6.dp),
    )
}

@Composable
private fun OrDivider() {
    val palette = LocalMakeOutPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(1.dp).background(palette.outline))
        Text(
            "or",
            style = MakeOutTypography.labelMedium,
            color = palette.textTertiary,
            modifier = Modifier.padding(horizontal = 14.dp),
        )
        Box(Modifier.weight(1f).height(1.dp).background(palette.outline))
    }
}

@Composable
fun AuthTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    enabled: Boolean = true,
) {
    val palette = LocalMakeOutPalette.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MakeOutTypography.labelMedium, color = palette.textSecondary)
        MakeOutTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            placeholder = {
                Text(placeholder, style = MakeOutTypography.bodyLarge, color = palette.textTertiary)
            },
            textStyle = MakeOutTypography.bodyLarge,
            singleLine = singleLine,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            shape = RoundedCornerShape(18.dp),
            colors = makeOutTextFieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Kept for existing call sites that used the old name. */
@Composable
fun DarkTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    enabled: Boolean = true,
) = AuthTextField(value, onValueChange, label, placeholder, keyboardType, modifier, singleLine, enabled)
