package com.makeout.app.feature.update

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutRadius
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.MakeOutBackground
import com.makeout.app.core.designsystem.component.clickableNoRipple
import com.makeout.app.core.update.UpdatePhase
import com.makeout.app.core.update.UpdateUiState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import kotlin.math.roundToInt

/**
 * Blocking update gate.
 *
 * There is deliberately no close, skip, later or outside-tap action. Back is
 * consumed while a mandatory update is pending. Android's own installer UI is
 * shown after the download, and the member returns here until the installed
 * version satisfies the policy.
 */
@Composable
fun UpdateScreen(
    state: UpdateUiState,
    onUpdate: () -> Unit,
    onRetry: () -> Unit,
    onOpenInstallSettings: () -> Unit,
) {
    BackHandler(enabled = true) { /* no back door into the app */ }

    MakeOutBackground {
        Box(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(MakeOutColors.Card)
                    .border(1.dp, MakeOutColors.Outline, RoundedCornerShape(28.dp))
                    .padding(22.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.linearGradient(listOf(MakeOutColors.Pink, MakeOutColors.Orange)),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            tint = MakeOutColors.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "UPDATE",
                        style = MakeOutTypography.labelLarge,
                        color = MakeOutColors.Pink,
                    )
                }

                Spacer(Modifier.height(14.dp))

                when (state.phase) {
                    UpdatePhase.DOWNLOADING,
                    UpdatePhase.VERIFYING,
                    UpdatePhase.INSTALLING,
                    -> DownloadBody(state)

                    else -> RequiredBody(
                        state = state,
                        onUpdate = onUpdate,
                        onRetry = onRetry,
                        onOpenInstallSettings = onOpenInstallSettings,
                    )
                }
            }
        }
    }
}

@Composable
private fun RequiredBody(
    state: UpdateUiState,
    onUpdate: () -> Unit,
    onRetry: () -> Unit,
    onOpenInstallSettings: () -> Unit,
) {
    val info = state.info
    Text(
        if (info != null) "MakeOut ${info.versionName}" else "Update required",
        style = MakeOutTypography.headlineMedium,
        color = MakeOutColors.TextPrimary,
    )
    Spacer(Modifier.height(4.dp))
    Text(
        "Installed: ${state.installedVersionName.ifBlank { "unknown" }} (${state.installedVersionCode})",
        style = MakeOutTypography.labelSmall,
        color = MakeOutColors.TextTertiary,
    )
    Spacer(Modifier.height(10.dp))
    Text(
        "This update is required to keep using MakeOut. You cannot continue until the new version is installed.",
        style = MakeOutTypography.bodySmall,
        color = MakeOutColors.TextSecondary,
    )

    if (info?.releaseNotes?.isNotEmpty() == true) {
        Spacer(Modifier.height(14.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .height(190.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            info.releaseNotes.forEach { note ->
                Row(Modifier.fillMaxWidth()) {
                    Text("•", style = MakeOutTypography.bodySmall, color = MakeOutColors.Pink)
                    Spacer(Modifier.width(8.dp))
                    Text(note, style = MakeOutTypography.bodySmall, color = MakeOutColors.TextSecondary)
                }
            }
        }
    }

    state.error?.let { message ->
        Spacer(Modifier.height(12.dp))
        Text(
            message,
            style = MakeOutTypography.bodySmall,
            color = MakeOutColors.Danger,
        )
        TextButton(onClick = onOpenInstallSettings) {
            Text("Open install settings", color = MakeOutColors.Pink)
        }
    }

    Spacer(Modifier.height(18.dp))
    PrimaryButton(
        text = when {
            state.phase == UpdatePhase.CHECKING -> "Checking…"
            state.info == null -> "Retry"
            else -> "Update Now"
        },
        enabled = state.phase != UpdatePhase.CHECKING,
        onClick = if (state.info == null) onRetry else onUpdate,
    )
}

@Composable
private fun DownloadBody(state: UpdateUiState) {
    val animated by animateFloatAsState(state.progress, label = "download-progress")
    val percent = (animated * 100).roundToInt()

    Text(
        when (state.phase) {
            UpdatePhase.VERIFYING -> "Verifying update…"
            UpdatePhase.INSTALLING -> "Opening the installer…"
            else -> "Downloading update"
        },
        style = MakeOutTypography.headlineMedium,
        color = MakeOutColors.TextPrimary,
    )
    Spacer(Modifier.height(6.dp))
    Text(
        state.info?.versionName?.let { "MakeOut $it" } ?: "MakeOut",
        style = MakeOutTypography.labelSmall,
        color = MakeOutColors.TextTertiary,
    )

    Spacer(Modifier.height(22.dp))
    LinearProgressIndicator(
        progress = { animated },
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(MakeOutRadius.pill)),
        color = MakeOutColors.Pink,
        trackColor = MakeOutColors.Outline,
    )
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            if (state.totalBytes > 0) "${formatBytes(state.downloadedBytes)} / ${formatBytes(state.totalBytes)}"
            else formatBytes(state.downloadedBytes),
            style = MakeOutTypography.labelSmall,
            color = MakeOutColors.TextSecondary,
        )
        Text("$percent%", style = MakeOutTypography.labelSmall, color = MakeOutColors.Pink)
    }

    Spacer(Modifier.height(18.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color = MakeOutColors.Pink,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            "Keep MakeOut open. Do not close the app.",
            style = MakeOutTypography.labelSmall,
            color = MakeOutColors.TextTertiary,
        )
    }
}

@Composable
private fun PrimaryButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(MakeOutRadius.pill))
            .background(
                if (enabled) Brush.horizontalGradient(listOf(MakeOutColors.Pink, MakeOutColors.Orange))
                else Brush.horizontalGradient(listOf(MakeOutColors.Outline, MakeOutColors.Outline)),
            )
            .clickableNoRipple(enabled, remember { MutableInteractionSource() }, onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MakeOutTypography.titleSmall,
            color = if (enabled) MakeOutColors.White else MakeOutColors.TextTertiary,
            textAlign = TextAlign.Center,
        )
    }
}

/** Small, dismissible warning when the update service could not be reached. */
@Composable
fun UpdateNoticeBanner(message: String, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .background(Color(0x1AFFC453))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            message,
            style = MakeOutTypography.labelSmall,
            color = MakeOutColors.Warning,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onDismiss) {
            Text("Dismiss", color = MakeOutColors.Warning)
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes <= 0 -> "0 MB"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
}
