@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.makeout.app.feature.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import com.makeout.app.core.designsystem.component.MakeOutTextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.makeout.app.core.common.Formatters
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutGradients
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.AboutSection
import com.makeout.app.core.designsystem.component.ActivityPill
import com.makeout.app.core.designsystem.component.ApproximateMapCard
import com.makeout.app.core.designsystem.component.BasicsInterestsSection
import com.makeout.app.core.designsystem.component.GlassIconButton
import com.makeout.app.core.designsystem.component.InfoSection
import com.makeout.app.core.designsystem.component.IdealSundaySection
import com.makeout.app.core.designsystem.component.MakeOutBackground
import com.makeout.app.core.designsystem.component.ProfilePromptsSection
import com.makeout.app.core.designsystem.component.MetaPill
import com.makeout.app.core.designsystem.component.NeonButton
import com.makeout.app.core.designsystem.component.PhotosMomentsSection
import com.makeout.app.core.designsystem.component.PhotoPager
import com.makeout.app.core.designsystem.component.RelationshipGoalsSection
import com.makeout.app.core.designsystem.component.SelectableChip
import com.makeout.app.core.designsystem.component.VerifiedBadge
import com.makeout.app.core.designsystem.component.makeOutTextFieldColors
import com.makeout.app.core.designsystem.component.clickableNoRipple
import com.makeout.app.domain.model.DiscoveryProfile
import androidx.compose.foundation.interaction.MutableInteractionSource

private val REPORT_REASONS = listOf(
    "Fake profile or catfishing",
    "Inappropriate photos",
    "Harassment or hate speech",
    "Spam or advertising",
    "Under 18",
    "Someone I know",
)

@Composable
fun ProfileDetailScreen(
    onBack: () -> Unit,
    onDismissed: () -> Unit,
    viewModel: ProfileDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val palette = LocalMakeOutPalette.current

    LaunchedEffect(state.dismissed) { if (state.dismissed) onDismissed() }

    MakeOutBackground {
        val profile = state.profile
        if (profile == null) {
            Column(
                Modifier.fillMaxSize().statusBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(Modifier.fillMaxWidth().padding(16.dp)) {
                    GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
                }
                Spacer(Modifier.height(80.dp))
                Text(
                    state.error ?: "Loading profile…",
                    style = MakeOutTypography.bodyMedium,
                    color = palette.textSecondary,
                )
            }
            return@MakeOutBackground
        }

        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            // The photo starts below the status bar. `statusBarsPadding` consumes
            // the inset for its children, so the controls row below does not add
            // a second, doubled top padding.
            Box(Modifier.fillMaxWidth().statusBarsPadding().height(520.dp)) {
                PhotoPager(
                    photos = profile.photos,
                    modifier = Modifier.fillMaxSize(),
                    variant = com.makeout.app.domain.model.ProfilePhoto.VARIANT_FULL,
                    tapToAdvance = true,
                )
                Box(Modifier.fillMaxSize().background(MakeOutGradients.cardScrim))

                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassIconButton(Icons.Rounded.Close, "Pass", viewModel::pass)
                        GlassIconButton(Icons.Rounded.MoreHoriz, "More", viewModel::openReport)
                    }
                }

                // First-view summary only: activity, name/age/verification, city.
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ActivityPill(lastActiveAt = profile.lastActiveAt, onDarkSurface = true)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = profile.age?.let { "${profile.displayName}, $it" } ?: profile.displayName,
                            style = MakeOutTypography.displayMedium,
                            color = MakeOutColors.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        VerifiedBadge(isVerified = profile.isVerified, size = 22.dp)
                    }
                    if (profile.isDemo) {
                        Text(
                            "Sample profile - not a real member",
                            style = MakeOutTypography.labelSmall,
                            color = MakeOutColors.Cyan,
                        )
                    }
                    profile.city?.let { city ->
                        Text(
                            "📍 $city",
                            style = MakeOutTypography.bodyMedium,
                            color = MakeOutColors.White.copy(alpha = 0.92f),
                        )
                    }
                }
            }

            // Independent information containers, revealed as the page scrolls.
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (profile.prompts.isNotEmpty()) {
                    ProfilePromptsSection(profile.prompts)
                } else {
                    IdealSundaySection(profile.idealSunday)
                }
                if (profile.bio.isNotBlank() && profile.bio != profile.idealSunday) {
                    AboutSection(profile.bio)
                }
                BasicsInterestsSection(profile)
                RelationshipGoalsSection(profile.relationshipGoals)
                PhotosMomentsSection(profile.photos)

                // Where the two of you approximately are. Rendered only when the
                // server can answer from generalised positions.
                state.map?.let { map ->
                    InfoSection(title = "Approximate location") {
                        ApproximateMapCard(map)
                    }
                }

                InfoSection(title = "Details") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        MetaPill(profile.intent.label, emoji = profile.intent.emoji)
                        profile.maritalStatus?.let { MetaPill(it.label, emoji = it.emoji) }
                        profile.heightCm?.let { MetaPill(Formatters.heightDual(it), emoji = "📏") }
                        profile.zodiac?.let { MetaPill(it.displayName, emoji = it.emoji) }
                        MetaPill(Formatters.distance(profile.distanceKm), emoji = "📍")
                    }
                    if (profile.photos.any { !it.caption.isNullOrBlank() }) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "Captions",
                            style = MakeOutTypography.titleSmall,
                            color = palette.textPrimary,
                        )
                        Spacer(Modifier.height(6.dp))
                        profile.photos.forEach { photo ->
                            photo.caption?.takeIf { it.isNotBlank() }?.let {
                                Text(
                                    "• $it",
                                    style = MakeOutTypography.bodySmall,
                                    color = palette.textSecondary,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "Distance is approximate. Precise location, email and phone numbers are never shared.",
                        style = MakeOutTypography.labelSmall,
                        color = palette.textTertiary,
                    )
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp)
                    .navigationBarsPadding(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                NeonButton(
                    text = "Pass",
                    onClick = viewModel::pass,
                    modifier = Modifier.weight(1f),
                    brush = Brush.horizontalGradient(listOf(palette.cardElevated, palette.card)),
                    contentColor = palette.textPrimary,
                )
                NeonButton(
                    text = "Like",
                    onClick = viewModel::like,
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.Favorite,
                    brush = Brush.horizontalGradient(listOf(MakeOutColors.Pink, MakeOutColors.Orange)),
                    contentColor = MakeOutColors.White,
                )
            }
        }

        state.actionMessage?.let { message ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(16.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.cardElevated)
                    .clickableNoRipple(true, remember { MutableInteractionSource() }, viewModel::dismissMessage)
                    .padding(14.dp),
            ) {
                Text(message, style = MakeOutTypography.bodySmall, color = MakeOutColors.Cyan)
            }
        }

        if (state.reportSheetOpen) {
            ReportBlockSheet(
                sending = state.reportSending,
                sent = state.reportSent,
                onDismiss = viewModel::closeReport,
                onReport = viewModel::report,
                onBlock = viewModel::block,
            )
        }
    }
}

@Composable
private fun ReportBlockSheet(
    sending: Boolean,
    sent: Boolean,
    onDismiss: () -> Unit,
    onReport: (String, String) -> Unit,
    onBlock: () -> Unit,
) {
    val palette = LocalMakeOutPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedReason by remember { mutableStateOf<String?>(null) }
    var details by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surface,
        scrimColor = Color(0xCC000000),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (sent) "Report received" else "Report or block",
                style = MakeOutTypography.headlineMedium,
                color = palette.textPrimary,
            )
            if (sent) {
                Text(
                    "Thanks. Our moderation team reviews reports within 24 hours. " +
                        "Blocking works immediately if you'd like them gone now.",
                    style = MakeOutTypography.bodyMedium,
                    color = palette.textSecondary,
                )
                NeonButton("Block this person", onClick = onBlock)
                Spacer(Modifier.height(10.dp))
                NeonButton(
                    text = "Close",
                    onClick = onDismiss,
                    brush = Brush.horizontalGradient(listOf(palette.cardElevated, palette.card)),
                    contentColor = palette.textPrimary,
                )
            } else {
                Text(
                    "Reports are confidential. The other person is never told who reported them.",
                    style = MakeOutTypography.bodySmall,
                    color = palette.textSecondary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    REPORT_REASONS.forEach { reason ->
                        SelectableChip(
                            label = reason,
                            selected = selectedReason == reason,
                            onClick = { selectedReason = reason },
                            selectedColor = MakeOutColors.Danger,
                        )
                    }
                }
                MakeOutTextField(
                    value = details,
                    onValueChange = { details = it.take(1000) },
                    placeholder = {
                        Text(
                            "Anything else we should know? (optional)",
                            style = MakeOutTypography.bodySmall,
                            color = palette.textTertiary,
                        )
                    },
                    minLines = 3,
                    shape = RoundedCornerShape(16.dp),
                    textStyle = MakeOutTypography.bodySmall,
                    colors = makeOutTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                NeonButton(
                    text = "Submit report",
                    onClick = { selectedReason?.let { onReport(it, details) } },
                    enabled = selectedReason != null && !sending,
                    loading = sending,
                    brush = Brush.horizontalGradient(listOf(MakeOutColors.Danger, MakeOutColors.Orange)),
                    contentColor = MakeOutColors.White,
                )
                Text(
                    "Blocking is immediate and also removes them from discovery, likes and matches.",
                    style = MakeOutTypography.labelSmall,
                    color = palette.textTertiary,
                )
                Spacer(Modifier.height(14.dp))
            }
        }
    }
}

/** Distance/badge helper kept for member-facing summary logic. */
@Suppress("unused")
private fun DiscoveryProfile.distanceLabel(): String = Formatters.distance(distanceKm)
